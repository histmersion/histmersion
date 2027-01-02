package com.histmersion
package web.kernel.request

import api.kernel.ApiKey

import com.raquo.laminar.api.L.{EventStream, Signal, Var}

enum Reachability derives CanEqual:
  case Unknown, Answering, Unreachable

object Reachability:
  def after(answer: Fetcher.Answer): Reachability = answer match
    case Fetcher.Answer.Answered(_, _) => Answering
    case Fetcher.Answer.Unreachable    => Unreachable

  def watched(direct: Fetcher): Watched = Watched(direct)

  final class Watched private[Reachability] (direct: Fetcher):
    private val seen: Var[Reachability] = Var(Unknown)

    val state: Signal[Reachability] = seen.signal.distinct

    val fetcher: Fetcher = Tapped(direct, seen)

  final private class Tapped(direct: Fetcher, seen: Var[Reachability]) extends Fetcher:
    def send(call: Call): EventStream[Fetcher.Answer] = direct.send(call).tapEach(answer => seen.set(after(answer)))

    override def sendWatched(call: Call, watch: Fetcher.Share => Unit): EventStream[Fetcher.Answer] =
      direct.sendWatched(call, watch).tapEach(answer => seen.set(after(answer)))

    def open(key: ApiKey): EventStream[Fetcher.Answer] = direct.open(key).tapEach(answer => seen.set(after(answer)))
