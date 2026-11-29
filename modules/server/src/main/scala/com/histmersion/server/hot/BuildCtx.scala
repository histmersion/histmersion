package com.histmersion
package server.hot

import com.histmersion.util.jobs.{Carried, Pinning}

import hearth.kindlings.optics.syntax.*
import com.histmersion.config.{HotNode, HotPlan}
import ox.{supervised, Ox}

import java.util.concurrent.{CompletableFuture, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}
import java.util.concurrent.locks.ReentrantLock
import scala.concurrent.duration.*
import scala.util.control.NonFatal
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Server)
final class BuildCtx[C, A] private[hot] (
    val config: C,
    val previous: Option[A],
    val previousConfig: Option[C],
    val changed: List[BuildCtx.Changed],
    dep: Hot.Graph.Def.Name => Any
):
  def apply[B](h: Hot[B]): B =
    dep(h.name).asInstanceOf[B]

object BuildCtx:
  export HotNode.Name as Changed
