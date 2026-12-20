package com.histmersion
package web.kernel.route

import com.raquo.laminar.api.L.{Signal, Var}
import org.scalajs.dom.{window, Event}

import scala.scalajs.js.undefined

final class HashState[S] private (hashed: Hashed[S], start: S)(using CanEqual[S, S]):
  private val held: Var[S] = Var(start)

  val current: Signal[S] = held.signal

  def now(): S = held.now()

  def update(change: S => S): Unit =
    val changed = change(held.now())
    if changed != held.now() then
      window.history.replaceState(undefined, "", HashState.address(hashed, changed))
      held.set(changed)

  private def returned(): Unit =
    val read = HashState.here(hashed)
    if read != held.now() then held.set(read)

object HashState:
  private def here[S](hashed: Hashed[S]): S = hashed.state(Hashed.entries(window.location.hash))

  private def address[S](hashed: Hashed[S], state: S): String =
    val fragment = Hashed.fragment(hashed.entries(state))
    val here = window.location.href.takeWhile(_ != '#')
    if fragment.isEmpty then here else s"$here#$fragment"

  def apply[S](using hashed: Hashed[S])(using CanEqual[S, S]): HashState[S] =
    val state = new HashState[S](hashed, here(hashed))
    window.addEventListener("hashchange", (_: Event) => state.returned())
    window.addEventListener("popstate", (_: Event) => state.returned())
    state
