package com.goonercraft.client.model;

import com.geckolib.loading.math.MathParser;
import com.geckolib.loading.math.MolangQueries;
import com.geckolib.loading.math.Operator;
import com.geckolib.loading.math.value.Variable;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.goonercraft.Main;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.neoforged.fml.ModContainer;

/// GeckoLib 3 turned every unknown name in an animation expression into a variable (0 until the mod set it with
/// `parser.setValue`). GeckoLib 5 only accepts registered names or lower-case `a.b` names; any other name makes the
/// whole animation fail to bake, and GeckoLib then skips it (only a stack trace on stderr), so the scenes that play
/// it get stuck. This registers every such name used by the mod's animation files before GeckoLib loads them.
public final class PortMolangVariables {
   /// Same as GeckoLib's `MathParser.VARIABLE_FORMAT`.
   private static final Pattern GECKOLIB_VARIABLE = Pattern.compile("^[a-z_]+(\\.\\w+)+$");
   private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_.]*");
   private static Map<String, Variable> variables;

   private PortMolangVariables() {
   }

   /// Client only, from the mod constructor (before the first resource reload): scans the mod's own animation files.
   public static void portRegister(ModContainer container) {
      Set<String> names = new TreeSet<>();
      String folder = "assets/" + Main.MODID + "/geckolib/animations/";
      try {
         container.getModInfo().getOwningFile().getFile().getContents().visitContent(folder, (path, resource) -> {
            if (path.endsWith(".json")) {
               try (InputStreamReader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
                  portCollect(JsonParser.parseReader(reader), names);
               } catch (Exception exception) {
                  Main.LOGGER.warn("Could not scan animation file {} for Molang variables: {}", path, exception.toString());
               }
            }
         });
      } catch (Exception exception) {
         Main.LOGGER.warn("Could not scan the animation files for Molang variables: {}", exception.toString());
      }

      Main.LOGGER.info("Registered {} legacy Molang variable names", portRegisterAll(names));
   }

   /// For animation json read at run time (custom models), before it is baked.
   public static void portRegister(JsonObject animationFile) {
      Set<String> names = new TreeSet<>();
      portCollect(animationFile, names);
      portRegisterAll(names);
   }

   private static void portCollect(JsonElement element, Set<String> names) {
      if (element.isJsonObject()) {
         for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            portCollect(entry.getValue(), names);
         }
      } else if (element.isJsonArray()) {
         for (JsonElement child : element.getAsJsonArray()) {
            portCollect(child, names);
         }
      } else if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
         Matcher matcher = NAME.matcher(element.getAsString());
         while (matcher.find()) {
            names.add(matcher.group());
         }
      }
   }

   /// Registers the names GeckoLib 5 would reject (never touches built-in queries or functions).
   private static int portRegisterAll(Set<String> names) {
      int count = 0;
      for (String name : names) {
         if (MolangQueries.isExistingVariable(name) || MathParser.isFunctionRegistered(name) || MathParser.isFunctionRegistered(name.toLowerCase(java.util.Locale.ROOT))
            || Operator.isOperator(name)) {
            continue;
         }

         if (GECKOLIB_VARIABLE.matcher(name).matches()) {
            continue;
         }

         // stored lower case; the same instance as MathParser.setVariable/getVariableFor(name) (GalathNpcModel)
         Variable variable = MathParser.getVariableFor(name);
         MathParser.registerVariable(variable);
         if (!name.equals(name.toLowerCase(java.util.Locale.ROOT))) {
            portPutExact(name, variable);
         }

         count++;
      }

      return count;
   }

   /// GeckoLib checks `isExistingVariable` with the name as written, but stores names lower case.
   @SuppressWarnings("unchecked")
   private static void portPutExact(String name, Variable variable) {
      try {
         if (variables == null) {
            Field field = MolangQueries.class.getDeclaredField("VARIABLES");
            field.setAccessible(true);
            variables = (Map<String, Variable>)field.get(null);
         }

         variables.put(name, variable);
      } catch (ReflectiveOperationException | RuntimeException exception) {
         Main.LOGGER.warn("Could not register mixed-case Molang variable {}: {}", name, exception.toString());
      }
   }
}
