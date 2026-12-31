package com.histmersion
package api.samples.personal

import api.personal.Seen
import api.samples.WireSample
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonValueCodec}

object PersonalSamples:
  private def decoded[T](json: String)(using codec: JsonValueCodec[T]): T = readFromString[T](json)

  def earlier: Seen.At = decoded[Seen.At]("\"2026-12-20T07:00:00Z\"")

  def later: Seen.At = decoded[Seen.At]("\"2026-12-20T12:00:00Z\"")

  private def changed(board: Seen.Board, count: Option[Seen.Count]): Seen.Counter =
    Seen.Counter(board, count, latest = Some(later), seen = Some(earlier), Seen.Fresh(literal = true))

  private def seen(board: Seen.Board, count: Option[Seen.Count]): Seen.Counter =
    Seen.Counter(board, count, latest = Some(earlier), seen = Some(later), Seen.Fresh(literal = false))

  def counters: Seen.Counters =
    Seen.Counters(
      Vector(
        changed(Seen.Board("goals"), None),
        changed(Seen.Board("tasks"), Some(Seen.Count(12))),
        seen(Seen.Board("approvals"), Some(Seen.Count(3))),
        seen(Seen.Board("acquire"), Some(Seen.Count(460))),
        Seen.Counter(Seen.Board("log"), None, latest = Some(later), seen = None, Seen.Fresh(literal = true))
      )
    )

  def exported: Vector[WireSample] = Vector(WireSample.of(WireSample.File("personal/counters"), counters))
