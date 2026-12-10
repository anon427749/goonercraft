package com.goonercraft.util;

import java.util.HashMap;
import java.util.Set;
import java.util.Map.Entry;

/**
 * <b>Role.</b> Minimal two-way map (K->V and V->K) with consistent mutation
 * invariants: every {@link #put} keeps both directions in sync, {@link #removeByKey}
 * removes both entries. Used by {@link com.goonercraft.save.GalathOwnersData} for player<->galath
 * ownership pairs.
 * <p>
 * <b>Invariant.</b> {@link #put} with an existing value silently drops the old
 * reverse mapping (the value is re-bound to the new key) — callers relying on
 * multi-mapping must not use this class.
 */
public class BiDirectionalMap<K, V> {
   private final HashMap<K, V> keyToValue = new HashMap<>();
   private final HashMap<V, K> valueToKey = new HashMap<>();

   public void put(K key, V value) {
      Object oldValue = this.keyToValue.put((K)key, (V)value);
      this.valueToKey.remove(oldValue);
      this.valueToKey.put((V)value, (K)key);
   }

   public V getByKey(K key) {
      return this.keyToValue.get(key);
   }

   public K getByValue(V value) {
      return this.valueToKey.get(value);
   }

   public int size() {
      return this.keyToValue.size();
   }

   public void removeByKey(K key) {
      Object removedValue = this.keyToValue.get(key);
      if (removedValue != null) {
         this.keyToValue.remove(key);
         this.valueToKey.remove(removedValue);
      }
   }

   public Set<Entry<K, V>> entrySet() {
      return this.keyToValue.entrySet();
   }

   public Set<K> keySet() {
      return this.keyToValue.keySet();
   }

   public Set<V> valueSet() {
      return this.valueToKey.keySet();
   }

   public void clear() {
      this.valueToKey.clear();
      this.keyToValue.clear();
   }

}
