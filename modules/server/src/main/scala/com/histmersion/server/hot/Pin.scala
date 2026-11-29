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
import com.histmersion.util.jobs.Pinning
import sttp.monad.MonadError
import sttp.shared.Identity
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.{EndpointInterceptor, RequestHandler, RequestInterceptor, RequestResult, Responder}
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Server)
final class Pin private[hot] (private[hot] val snap: Hot.Graph.Snap[?]):
  private val released = AtomicBoolean(false)
  def generation: Hot.Graph.Generation = snap.generation
  def release(): Unit = if released.compareAndSet(false, true) then snap.release()

object Pin:

  final class Requests(pins: Pinning) extends RequestInterceptor[Identity]:
    def apply[R, B](
        responder: Responder[Identity, B],
        requestHandler: EndpointInterceptor[Identity] => RequestHandler[Identity, R, B]
    ): RequestHandler[Identity, R, B] =
      val next = requestHandler(EndpointInterceptor.noop)
      new RequestHandler[Identity, R, B]:
        def apply(request: ServerRequest, endpoints: List[ServerEndpoint[R, Identity]])(using
            monad: MonadError[Identity]
        ): RequestResult[B] =
          pins.pinned(next(request, endpoints))
