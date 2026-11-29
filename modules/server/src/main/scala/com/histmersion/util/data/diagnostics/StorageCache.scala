package com.histmersion
package util.data.diagnostics

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.{CompletableFuture, ExecutionException, TimeoutException, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import com.histmersion.api.maintenance.Storage
import io.github.iltotore.iron.constraint.any.Pure
import scala.util.control.NonFatal
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Global, "pending G15 (no globals; everything from config)")
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class StorageCache(
    prepare: () => () => Storage.Report,
    ttlMillis: () => StorageCache.TimeToLive,
    clock: () => StorageCache.Instant = () => StorageCache.Instant(System.currentTimeMillis()),
    spawn: (() => Unit) => Unit = r => { val _ = Thread.ofVirtual().name("histmersion-storage").start(() => r()) }
):

  private val last = AtomicReference[Option[(Long, Storage.Report)]](None)
  private val running = AtomicReference[Option[CompletableFuture[Storage.Report]]](None)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def get(waitMillis: StorageCache.WaitMillis): Storage.Report =
    last.get match
      case Some((at, r)) if clock().value - at < ttlMillis().value => r
      case Some((_, r))                                            =>
        val _ = kick()
        r.modify(_.measuring).setTo(Storage.Report.Measuring.Measuring)
      case None =>
        val f = kick()
        try f.get(math.max(0L, waitMillis.value: Long), TimeUnit.MILLISECONDS)
        catch
          case _: TimeoutException   => Storage.Report(measuring = Storage.Report.Measuring.Measuring)
          case e: ExecutionException =>
            Storage.Report(problems =
              List(Storage.Report.Problems(s"storage: ${Option(e.getCause).getOrElse(e).getMessage}"))
            )
          case _: InterruptedException => Storage.Report(measuring = Storage.Report.Measuring.Measuring)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def kick(): CompletableFuture[Storage.Report] =
    running.get match
      case Some(f) => f
      case None    =>
        val f = CompletableFuture[Storage.Report]()
        val claimed: Option[CompletableFuture[Storage.Report]] = Some(f)
        if !running.compareAndSet(None, claimed) then kick()
        else
          val work = scala.util.Try(prepare())
          spawn { () =>
            try
              val r = work.get()
              last.set(Some((clock().value, r)))
              f.complete(r)
            catch
              case NonFatal(e) =>
                scribe.warn(s"storage: the measurement failed: ${e.getMessage}")
                f.completeExceptionally(e)
            finally running.set(None)
            ()
          }
          f

object StorageCache:
  type TimeToLive = TimeToLive.T
  object TimeToLive extends Newtype[Long, Pure]
  type WaitMillis = WaitMillis.T
  object WaitMillis extends Newtype[Long, Pure]
  type Instant = Instant.T
  object Instant extends Newtype[Long, Pure]
