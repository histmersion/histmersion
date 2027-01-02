package com.histmersion
package api.automation.floor

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

@encodedName("Floor")
final case class FloorView(
    mode: FloorView.Text,
    draining: FloorView.Flag,
    nodes: Vector[FloorView.Node],
    lines: Vector[FloorView.Line]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object FloorView:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[floor] def beyond(total: Count, shown: Int): Int = (unwrap(total) - shown).max(0)
  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]
  type Minutes = Minutes.T
  object Minutes extends Newtype[Long, Pure]

  @encodedName("FloorFamily")
  enum Family derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("agent") case Agent
    @named("machine") case Machine
    @named("buffer") case Buffer
    @named("person") case Person
    @named("control") case Control

  @encodedName("FloorBuilding")
  enum Building derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("radar") case Radar
    @named("shed") case Shed
    @named("library") case Library
    @named("drafting") case Drafting
    @named("board") case Board
    @named("writer") case Writer
    @named("magnifier") case Magnifier
    @named("booth") case Booth
    @named("tray") case Tray
    @named("tower") case Tower
    @named("workshop") case Workshop

  @encodedName("FloorStatus")
  enum Status derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("working") case Working
    @named("scheduled") case Scheduled
    @named("issue") case Issue
    @named("idle") case Idle

    def word: Text = this match
      case Working   => Text("working")
      case Scheduled => Text("scheduled")
      case Issue     => Text("stopped")
      case Idle      => Text("idle")

  @encodedName("FloorDecider")
  enum Decider derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("you") case You
    @named("autopilot") case Autopilot

  @encodedName("FloorOpens")
  enum Opens derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("runs") case Runs
    @named("managers") case Managers
    @named("approvals") case Approvals
    @named("acquire") case Acquire
    @named("tasks") case Tasks
    @named("scheduler") case Scheduler

  @encodedName("FloorCard")
  final case class Card(label: Text, reason: Text, waitedMinutes: Option[Minutes])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FloorNode")
  final case class Node(
      id: Id,
      label: Text,
      family: Family,
      building: Building,
      models: Flag,
      decider: Option[Decider],
      status: Status,
      reason: Option[Text],
      queued: Count,
      running: Count,
      cards: Vector[Card],
      sign: Text,
      opens: Opens
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FloorLine")
  final case class Line(from: Id, to: Id, status: Status, reason: Option[Text], handler: Text, count: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  def markdown(floor: FloorView): Markdown =
    val labels = floor.nodes.map(node => node.id -> node.label.shown).toMap
    def named(id: Id): String = labels.getOrElse(id, id.shown)
    Markdown.lines(
      Vector(
        s"floor: ${floor.mode.shown} pass" + (if floor.draining == Flag(literal = true) then "; draining" else ""),
        "",
        "| from | to | status | reason | handler | waiting |",
        "|---|---|---|---|---|---|"
      ) ++ floor.lines.map(line =>
        s"| ${named(line.from)} | ${named(line.to)} | ${line.status.word.shown} | ${line.reason.fold("")(_.shown)} | " +
          s"${line.handler.shown} | ${line.count.shown} |"
      ) ++ Vector(
        "",
        "| node | queue (next first) | in progress |",
        "|---|---|---|"
      ) ++ floor.nodes.map(node =>
        val shownCards = node.cards.map(_.label.shown)
        val more = Count.beyond(node.queued, shownCards.size)
        val queue = (if shownCards.isEmpty then "—" else shownCards.mkString(", ")) +
          (if more > 0 then s" (+$more)" else "")
        s"| ${node.label.shown} | $queue | ${node.sign.shown} |"
      )
    )
