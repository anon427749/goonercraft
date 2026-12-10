package com.goonercraft.porttest;

import com.goonercraft.Main;
import com.goonercraft.client.util.HangWatchdog;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/// Dev-only: a live line into a running test client, so a change can be checked in seconds instead of a test run.
///
/// **Bridge** (test clients only: `-Dgoonercraft.devbridge`, set by build.gradle when the runner gives a game folder):
/// a small HTTP server on 127.0.0.1, port 25700 + slot (run = 0, run_s1 = 1, ...), written with its token to
/// `<game folder>/bridge.txt`. Every request needs `?token=` or the header `X-Token`. Plain endpoints (curl, tools/dev.ps1):
///
/// - `GET /status`: tick ages of the client and server threads (a hang shows here), screen, player, fps, hot swap state
/// - `GET /threads?name=Render`: stack traces (all threads without `name`)
/// - `POST /cmd` (body: a command without `/`): run on the server as an operator at the player, output captured
/// - `POST /client` (body: a command): sent from the client like typed in chat (client commands: `porttest`, ...)
/// - `GET /shot?name=x`: screenshot to `screenshots/dev_x.png`, answers its path
/// - `GET /log?lines=80&grep=PORTTEST`: the end of `logs/latest.log`
/// - `POST /probe` and `/sprobe` (body: an argument): [DevProbe#client] / [DevProbe#server] on the game's thread
///   (edit them, compile, the hot swap puts them in: ad hoc questions without a test)
///
/// The same tools speak MCP (JSON-RPC over HTTP POST at `/mcp`) for an MCP client.
///
/// Calls into the game wait at most 10 s; a call that times out answers with the game threads' stacks (a hang).
///
/// **Watchdog**: production code now (client.util.HangWatchdog, every client): `/status` and `/threads` read it.
public final class DevBridge {
   /// The client's clock follows a faster server tick rate while set (mixin/PortFastClockMixin; scene test `speed=N`).
   private static boolean started;
   private static String token;
   private static Path gameDir;

   /// Starts the bridge (test clients); once, from the first client tick. The watchdog is production code
   /// (client.util.HangWatchdog: the play copy has it too); the bridge reads its tick times.
   /// Frame recorder (`POST /probe rec <name> <frames> <every>` via DevProbe): every `recordEvery` rendered frames one
   /// screenshot `rec_<name>_<n>.png`, `recordLeft` more to go. Turn them into a video with ffmpeg (tools/record.sh).
   public static volatile String recordName;
   public static volatile int recordLeft;
   public static volatile int recordEvery = 1;
   static int recordFrame;
   static int recordIndex;
   /// Walking forward each tick while set (videos of walking; a key pressed from code doesn't move the player).
   public static volatile boolean walk;
   /// Walks to his left instead of forward (a side view of his legs from the camera behind him).
   public static volatile boolean walkSide;

   @SubscribeEvent
   public void onRenderFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
      if (recordName == null || recordLeft <= 0) {
         return;
      }

      if (recordFrame++ % Math.max(1, recordEvery) != 0) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      String file = String.format(java.util.Locale.ROOT, "rec_%s_%04d.png", recordName, recordIndex++);
      Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1, message -> {
      });
      if (--recordLeft <= 0) {
         recordName = null;
      }
   }

   @SubscribeEvent
   public void onClientTick(ClientTickEvent.Post event) {
      if (walk && Minecraft.getInstance().player != null) {
         var player = Minecraft.getInstance().player;
         double yaw = Math.toRadians(player.getYRot() - (walkSide ? 90.0 : 0.0));
         player.setDeltaMovement(-Math.sin(yaw) * 0.2, player.getDeltaMovement().y, Math.cos(yaw) * 0.2);
      }

      if (!started) {
         started = true;
         gameDir = Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath().normalize();   // "run/." -> "run"
         if (System.getProperty("goonercraft.devbridge") != null) {
            startBridge();
         }
      }
   }

   static String stacks(String name) {
      return HangWatchdog.stacks(name);
   }

   // ============================================================ bridge

   private static void startBridge() {
      String folder = gameDir.getFileName().toString();
      int slot = folder.startsWith("run_s") ? parse(folder.substring(5), 0) : 0;
      int port = 25700 + slot;
      token = Long.toHexString(new java.security.SecureRandom().nextLong() & Long.MAX_VALUE);
      Thread thread = new Thread(() -> {
         try (ServerSocket socket = new ServerSocket(port, 16, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
            Files.writeString(gameDir.resolve("bridge.txt"), port + " " + token);
            Main.LOGGER.info("PORTDEV bridge on 127.0.0.1:{}", port);
            while (true) {
               Socket client = socket.accept();
               Thread worker = new Thread(() -> serve(client), "dev-bridge-call");
               worker.setDaemon(true);
               worker.start();
            }
         } catch (IOException exception) {
            Main.LOGGER.info("PORTDEV bridge failed: {}", exception.toString());
         }
      }, "dev-bridge");
      thread.setDaemon(true);
      thread.start();
   }

   private static int parse(String text, int fallback) {
      try {
         return Integer.parseInt(text.trim());
      } catch (NumberFormatException exception) {
         return fallback;
      }
   }

   private static void serve(Socket socket) {
      try (socket) {
         socket.setSoTimeout(60000);
         InputStream in = socket.getInputStream();
         String requestLine = readLine(in);
         if (requestLine == null || requestLine.isEmpty()) {
            return;
         }

         Map<String, String> headers = new HashMap<>();
         for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            if (colon > 0) {
               headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
         }

         int length = parse(headers.getOrDefault("content-length", "0"), 0);
         byte[] bodyBytes = in.readNBytes(length);
         String body = new String(bodyBytes, StandardCharsets.UTF_8);
         String[] parts = requestLine.split(" ");
         String target = parts.length > 1 ? parts[1] : "/";
         String path = target.contains("?") ? target.substring(0, target.indexOf('?')) : target;
         Map<String, String> query = query(target.contains("?") ? target.substring(target.indexOf('?') + 1) : "");
         String given = query.getOrDefault("token", headers.getOrDefault("x-token", bearer(headers.get("authorization"))));
         if (!token.equals(given)) {
            respond(socket.getOutputStream(), 403, "text/plain", "bad token\n");
            return;
         }

         if (path.equals("/mcp")) {
            respond(socket.getOutputStream(), 200, "application/json", Mcp.handle(body));
            return;
         }

         String result = switch (path) {
            case "/status" -> status();
            case "/threads" -> stacks(query.get("name"));
            case "/cmd" -> serverCommand(body.trim());
            case "/client" -> clientCommand(body.trim());
            case "/shot" -> screenshot(query.getOrDefault("name", "shot"));
            case "/log" -> log(parse(query.getOrDefault("lines", "80"), 80), query.get("grep"));
            case "/probe" -> onClient(() -> DevProbe.client(body.trim()));
            case "/sprobe" -> onServer(() -> DevProbe.server(body.trim()));
            case "/snapshot" -> onServer(DevBridge::snapshot);
            default -> "endpoints: /status /threads?name= /cmd /client /shot?name= /log?lines=&grep= /probe /sprobe /mcp\n";
         };
         respond(socket.getOutputStream(), 200, "text/plain; charset=utf-8", result.endsWith("\n") ? result : result + "\n");
      } catch (Exception exception) {
         Main.LOGGER.info("PORTDEV bridge call failed: {}", exception.toString());
      }
   }

   private static String bearer(String header) {
      return header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : "";
   }

   private static Map<String, String> query(String text) {
      Map<String, String> map = new HashMap<>();
      for (String pair : text.split("&")) {
         if (pair.isEmpty()) {
            continue;
         }

         int eq = pair.indexOf('=');
         String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
         map.put(key, eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
      }

      return map;
   }

   private static String readLine(InputStream in) throws IOException {
      ByteArrayOutputStream line = new ByteArrayOutputStream();
      for (int b = in.read(); b != -1; b = in.read()) {
         if (b == '\n') {
            return line.toString(StandardCharsets.UTF_8).replace("\r", "");
         }

         line.write(b);
      }

      return line.size() == 0 ? null : line.toString(StandardCharsets.UTF_8);
   }

   private static void respond(OutputStream out, int code, String type, String text) throws IOException {
      byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
      out.write(("HTTP/1.1 " + code + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n")
         .getBytes(StandardCharsets.UTF_8));
      out.write(bytes);
      out.flush();
   }

   // ============================================================ tools

   /// Runs on the client thread, waits at most 10 s; on a timeout answers with the game threads' stacks.
   static String onClient(Supplier<String> work) {
      return await(Minecraft.getInstance().submit(work), "client");
   }

   static String onServer(Supplier<String> work) {
      MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
      return server == null ? "no world loaded" : await(server.submit(work), "server");
   }

   private static String await(CompletableFuture<String> future, String side) {
      try {
         return future.get(10, TimeUnit.SECONDS);
      } catch (java.util.concurrent.TimeoutException exception) {
         return "TIMEOUT: the " + side + " thread didn't answer in 10 s (hung or busy)\n\n" + stacks("Render thread") + "\n" + stacks("Server thread");
      } catch (Exception exception) {
         Throwable cause = exception.getCause() != null ? exception.getCause() : exception;
         java.io.StringWriter trace = new java.io.StringWriter();
         cause.printStackTrace(new java.io.PrintWriter(trace));
         return "ERROR " + trace;
      }
   }

   static String status() {
      long now = System.currentTimeMillis();
      Minecraft mc = Minecraft.getInstance();
      MinecraftServer server = mc.getSingleplayerServer();
      StringBuilder out = new StringBuilder();
      out.append("client thread: last tick ").append(now - HangWatchdog.lastClientTick).append(" ms ago, ticks ").append(HangWatchdog.clientTicks).append('\n');
      out.append("server thread: ").append(server == null ? "no world" : "last tick " + (now - HangWatchdog.lastServerTick) + " ms ago").append('\n');
      if (server != null) {   // the runner checks it before giving a test client a job (tools/run_client.ps1)
         out.append("world: ").append(server.getWorldData().getLevelName()).append(System.lineSeparator().substring(System.lineSeparator().length() - 1));
      }
      out.append("fps: ").append(mc.getFps()).append('\n');
      out.append("screen: ").append(mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName()).append('\n');
      if (mc.player != null) {
         out.append("player: ").append(String.format(Locale.ROOT, "%.2f %.2f %.2f yaw %.1f pitch %.1f", mc.player.getX(), mc.player.getY(),
            mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot())).append(" hand ").append(mc.player.getMainHandItem()).append('\n');
         var girl = com.goonercraft.genderfluid.GenderFluid.girlOf(mc.player);
         if (girl != null) {
            out.append("is a girl: ").append(girl.getClass().getSimpleName()).append(" action ").append(girl.getCurrentAction()).append('\n');
         }
      }

      try {
         out.append("hot swap: ").append(Files.readString(gameDir.resolve("hotswap.txt")).trim()).append('\n');
      } catch (IOException exception) {
         out.append("hot swap: no status\n");
      }

      return out.toString();
   }

   /// A server command as an operator at the player (or the world spawn), its chat output captured.
   static String serverCommand(String command) {
      String line = command.startsWith("/") ? command.substring(1) : command;
      return onServer(() -> {
         MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
         List<String> output = new ArrayList<>();
         CommandSource capture = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
               output.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
               return true;
            }

            @Override
            public boolean acceptsFailure() {
               return true;
            }

            @Override
            public boolean shouldInformAdmins() {
               return false;
            }
         };
         var source = server.createCommandSourceStack().withSource(capture);
         List<ServerPlayer> players = server.getPlayerList().getPlayers();
         if (!players.isEmpty()) {
            ServerPlayer player = players.get(0);
            source = source.withEntity(player).withPosition(player.position()).withRotation(player.getRotationVector()).withLevel(player.level());
         }

         server.getCommands().performPrefixedCommand(source, line);
         return output.isEmpty() ? "(no output)" : String.join("\n", output);
      });
   }

   /// The judge for refactors: every registry entry, data pack entry, scene and character the mod has, one sorted line
   /// each, its namespace written as MOD (so a mod id rename diffs clean). Diff it before and after a change
   /// (tools/snapshot.sh): any other difference is a change in behaviour.
   static String snapshot() {
      MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
      java.util.TreeSet<String> lines = new java.util.TreeSet<>();
      java.util.function.Predicate<String> ours = ns -> ns.equals("goonercraft") || ns.equals("sexmod");   // old mod id kept so a snapshot of an old build diffs clean
      net.minecraft.core.registries.BuiltInRegistries.REGISTRY.listElements().forEach(holder -> {
         String registry = holder.key().identifier().toString();
         holder.value().keySet().forEach(id -> {
            if (ours.test(id.getNamespace())) {
               lines.add("registry " + registry + " MOD:" + id.getPath());
            }
         });
      });
      server.registryAccess().registries().forEach(entry -> {
         String registry = entry.key().identifier().toString();
         entry.value().keySet().forEach(id -> {
            if (ours.test(id.getNamespace())) {
               lines.add("data " + registry + " MOD:" + id.getPath());
            }
         });
      });
      com.goonercraft.scene.SceneDefinitions.sources().keySet().forEach(id -> lines.add("scene MOD:" + id.getPath()));
      com.goonercraft.character.CharacterDefinitions.sources().keySet().forEach(id -> lines.add("character MOD:" + id.getPath()));
      return String.join(System.lineSeparator().substring(System.lineSeparator().length() - 1), lines).replace("sexmod:", "MOD:").replace("goonercraft:", "MOD:");
   }

   static String clientCommand(String command) {
      String line = command.startsWith("/") ? command.substring(1) : command;
      return onClient(() -> {
         Minecraft mc = Minecraft.getInstance();
         if (mc.player == null) {
            return "no player";
         }

         mc.player.connection.sendCommand(line);
         return "sent";
      });
   }

   /// Screenshot of the next frame to `screenshots/dev_<name>.png`; answers its full path once written.
   static String screenshot(String name) {
      String safe = name.replaceAll("[^A-Za-z0-9_-]", "_");
      Path file = gameDir.resolve("screenshots").resolve("dev_" + safe + ".png");
      long before = Files.exists(file) ? file.toFile().lastModified() : 0;
      String sent = onClient(() -> {
         Minecraft mc = Minecraft.getInstance();
         Screenshot.grab(mc.gameDirectory, "dev_" + safe + ".png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
         });
         return "ok";
      });
      if (!sent.equals("ok")) {
         return sent;
      }

      long until = System.currentTimeMillis() + 10000;
      while (System.currentTimeMillis() < until) {   // the image is written off the render thread
         if (Files.exists(file) && file.toFile().lastModified() > before && file.toFile().length() > 0) {
            try {
               Thread.sleep(150);
            } catch (InterruptedException ignored) {
            }

            return file.toString();
         }

         try {
            Thread.sleep(50);
         } catch (InterruptedException exception) {
            break;
         }
      }

      return "screenshot not written in 10 s";
   }

   static String log(int lines, String grep) {
      try {
         List<String> all = Files.readAllLines(gameDir.resolve("logs").resolve("latest.log"), StandardCharsets.UTF_8);
         List<String> kept = grep == null || grep.isEmpty() ? all : all.stream().filter(line -> line.contains(grep)).toList();
         return String.join("\n", kept.subList(Math.max(0, kept.size() - lines), kept.size()));
      } catch (IOException exception) {
         return "no log: " + exception;
      }
   }

   // ============================================================ MCP

   /// The bridge's tools as MCP (JSON-RPC over HTTP, one request per POST, no sessions or streams).
   static final class Mcp {
      private static final String[][] TOOLS = {
         {"status", "Game state: client/server thread tick ages (a hang shows here), screen, player, fps, hot swap state.", ""},
         {"threads", "Stack traces of the game threads whose name contains `name` (all threads if empty).", "name"},
         {"command", "Run a server command as an operator at the player (no leading /); answers its chat output.", "command"},
         {"client_command", "Send a command from the client as if typed in chat (client commands like porttest).", "command"},
         {"screenshot", "Screenshot of the game; answers the image.", "name"},
         {"log", "The last lines of the game log, optionally only lines containing `grep`.", "grep"},
         {"probe", "Run DevProbe.client(arg) on the client thread (edit it, compile, hot swap).", "arg"},
         {"server_probe", "Run DevProbe.server(arg) on the server thread.", "arg"},
      };

      static String handle(String body) {
         String id = field(body, "\"id\"");
         String method = string(body, "method");
         String result;
         switch (method) {
            case "initialize" -> result = "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"goonercraft-dev\",\"version\":\"1\"}}";
            case "notifications/initialized" -> {
               return "";
            }
            case "tools/list" -> {
               StringBuilder tools = new StringBuilder("{\"tools\":[");
               for (int i = 0; i < TOOLS.length; i++) {
                  String[] tool = TOOLS[i];
                  String props = tool[2].isEmpty() ? "{}" : "{\"" + tool[2] + "\":{\"type\":\"string\"}}";
                  tools.append(i > 0 ? "," : "").append("{\"name\":\"").append(tool[0]).append("\",\"description\":").append(json(tool[1]))
                     .append(",\"inputSchema\":{\"type\":\"object\",\"properties\":").append(props).append("}}");
               }

               result = tools.append("]}").toString();
            }
            case "tools/call" -> result = call(string(body, "name"), body);
            default -> {
               return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":-32601,\"message\":\"no method " + method + "\"}}";
            }
         }

         return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + result + "}";
      }

      private static String call(String name, String body) {
         int args = body.indexOf("\"arguments\"");
         String argBody = args < 0 ? "" : body.substring(args);
         String text = switch (name) {
            case "status" -> status();
            case "threads" -> stacks(string(argBody, "name"));
            case "command" -> serverCommand(string(argBody, "command"));
            case "client_command" -> clientCommand(string(argBody, "command"));
            case "screenshot" -> {
               String path = screenshot(string(argBody, "name").isEmpty() ? "mcp" : string(argBody, "name"));
               try {
                  byte[] png = Files.readAllBytes(Path.of(path));
                  yield "\u0000" + Base64.getEncoder().encodeToString(png) + "\u0000" + path;
               } catch (Exception exception) {
                  yield path;
               }
            }
            case "log" -> log(80, string(argBody, "grep"));
            case "probe" -> onClient(() -> DevProbe.client(string(argBody, "arg")));
            case "server_probe" -> onServer(() -> DevProbe.server(string(argBody, "arg")));
            default -> "no tool " + name;
         };
         if (text.startsWith("\u0000")) {   // an image: data then its path
            String[] parts = text.split("\u0000");
            return "{\"content\":[{\"type\":\"image\",\"data\":\"" + parts[1] + "\",\"mimeType\":\"image/png\"},{\"type\":\"text\",\"text\":" + json(parts[2]) + "}]}";
         }

         return "{\"content\":[{\"type\":\"text\",\"text\":" + json(text) + "}]}";
      }

      /// The raw JSON value after `key` (an id: number or string).
      private static String field(String body, String key) {
         int at = body.indexOf(key);
         if (at < 0) {
            return "null";
         }

         int colon = body.indexOf(':', at) + 1;
         int end = colon;
         while (end < body.length() && ",}".indexOf(body.charAt(end)) < 0) {
            end++;
         }

         return body.substring(colon, end).trim();
      }

      /// The string value of the first `"key": "..."` (JSON escapes undone).
      static String string(String body, String key) {
         int at = body.indexOf("\"" + key + "\"");
         if (at < 0) {
            return "";
         }

         int quote = body.indexOf('"', body.indexOf(':', at) + 1);
         if (quote < 0) {
            return "";
         }

         StringBuilder out = new StringBuilder();
         for (int i = quote + 1; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '"') {
               break;
            }

            if (c == '\\' && i + 1 < body.length()) {
               char next = body.charAt(++i);
               switch (next) {
                  case 'n' -> out.append('\n');
                  case 't' -> out.append('\t');
                  case 'u' -> {
                     out.append((char)Integer.parseInt(body.substring(i + 1, i + 5), 16));
                     i += 4;
                  }
                  default -> out.append(next);
               }
            } else {
               out.append(c);
            }
         }

         return out.toString();
      }

      static String json(String text) {
         StringBuilder out = new StringBuilder("\"");
         for (char c : text.toCharArray()) {
            switch (c) {
               case '"' -> out.append("\\\"");
               case '\\' -> out.append("\\\\");
               case '\n' -> out.append("\\n");
               case '\r' -> out.append("\\r");
               case '\t' -> out.append("\\t");
               default -> {
                  if (c < 0x20) {
                     out.append(String.format("\\u%04x", (int)c));
                  } else {
                     out.append(c);
                  }
               }
            }
         }

         return out.append('"').toString();
      }
   }
}
