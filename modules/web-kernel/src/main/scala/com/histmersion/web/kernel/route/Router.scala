package com.histmersion
package web.kernel.route

import com.raquo.laminar.api.L.{Signal, Var}
import org.scalajs.dom.{window, PopStateEvent}

import scala.scalajs.js.undefined

final class Router[R] private (addressed: Addressed[R], start: R):
  private val shown: Var[R] = Var(start)

  val current: Signal[R] = shown.signal

  def go(route: R): Unit =
    val target = Addressed.pathname(addressed.path(route))
    if target != window.location.pathname then window.history.pushState(undefined, "", target + window.location.hash)
    shown.set(route)

  private def returned(): Unit = shown.set(Router.here(addressed))

object Router:
  private def here[R](addressed: Addressed[R]): R =
    addressed.route(Addressed.segments(window.location.pathname)).getOrElse(addressed.home)

  def apply[R](using addressed: Addressed[R]): Router[R] =
    val router = new Router[R](addressed, here(addressed))
    window.addEventListener("popstate", (_: PopStateEvent) => router.returned())
    router
