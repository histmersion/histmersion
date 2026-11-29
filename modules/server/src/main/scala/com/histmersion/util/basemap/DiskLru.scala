package com.histmersion
package util.basemap

import com.histmersion.util.problem.Text.sentence
import com.histmersion.ByteCount
import com.histmersion.util.storage.{ByteSource, Store}

import java.io.IOException
import java.time.Instant
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final class DiskLru(store: Store, maxBytes: () => DiskLru.MaxBytes, ext: DiskLru.Ext = DiskLru.Ext("webp"))(using
    clock: java.time.Clock
):

  private val index = new java.util.LinkedHashMap[String, Long](256, 0.75f, true)
  private var total = 0L
  private var loaded = false

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def file(key: String, absent: Boolean): Store.Key =
    Store.Key.applyUnsafe(key + (if absent then ".none" else s".$ext"))

  private def done(written: Either[Store.Error, ?]): Unit =
    written.left.foreach(e => throw IOException(e.message.sentence))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def load(): Unit = if !loaded then
    loaded = true
    if store.isDirectory(Store.Key.Root) then
      val found = store.walk().flatMap { s =>
        val rel = s.key.value
        val key = rel.stripSuffix(s".$ext").stripSuffix(".none")
        Option.when(key != rel && !rel.endsWith(".tmp"))((key, s.size.value, s.modified.toEpochMilli))
      }
      found.sortBy(_._3).foreach { (k, n, _) => index.put(k, n); total += n }
      evict()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def evict(): Unit =
    val it = index.entrySet().iterator()
    while total > maxBytes().value && it.hasNext do
      val e = it.next()
      it.remove()
      total -= e.getValue
      val _ = store.delete(file(e.getKey, absent = false))
      val _ = store.delete(file(e.getKey, absent = true))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def get(key: DiskLru.Key): Option[Option[ByteSource.Content]] = synchronized {
    load()
    if !index.containsKey(key.value) then None
    else
      val _ = index.get(key.value)
      val f = file(key.value, absent = false)
      store.get(f) match
        case Some(b) =>
          store.touch(f, Instant.ofEpochMilli(clock.millis()))
          Some(Some(b.bytes()))
        case None if store.isFile(file(key.value, absent = true)) => Some(None)
        case None                                                 => total -= index.remove(key.value); None
  }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def put(key: DiskLru.Key, bytes: Option[ByteSource.Content]): Unit = synchronized {
    load()
    done(store.put(file(key.value, bytes.isEmpty), bytes.getOrElse(ByteSource.Content(Array.emptyByteArray))))
    Option(index.put(key.value, bytes.fold(0L)(_.value.length.toLong))).foreach(total -= _)
    total += bytes.fold(0L)(_.value.length.toLong)
    evict()
  }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def entries: DiskLru.EntryCount = synchronized { load(); DiskLru.EntryCount(index.size.toLong) }
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def bytes: ByteCount = synchronized { load(); ByteCount.applyUnsafe(total) }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def clear(): ByteCount = synchronized {
    val was = store.deleteTree(Store.Key.Root).fold(0L)(_.value)
    index.clear(); total = 0; loaded = false
    ByteCount.applyUnsafe(was)
  }

object DiskLru:
  export ByteSource.Content as Bytes
  type MaxBytes = MaxBytes.T
  object MaxBytes extends Newtype[Long, Pure]
  type EntryCount = EntryCount.T
  object EntryCount extends Newtype[Long, Pure]
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Ext = Ext.T
  object Ext extends Newtype[String, Pure]
