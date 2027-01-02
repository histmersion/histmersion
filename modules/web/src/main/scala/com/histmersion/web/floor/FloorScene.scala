package com.histmersion
package web.floor

import api.automation.floor.FloorView
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class FloorScene(layout: FloorLayout, stations: Vector[FloorScene.Station], tapes: Vector[FloorScene.Tape]):
  def moving: Boolean = stations.exists(_.active) || tapes.exists(_.status == FloorView.Status.Working)

object FloorScene:
  final case class Station(
      id: FloorView.Id,
      cell: FloorLayout.Cell,
      family: FloorView.Family,
      active: Boolean,
      drawing: FloorArt.Drawing,
      flag: Vector[FloorArt.Figure],
      cards: Vector[String],
      more: Option[String],
      label: String,
      sign: String,
      focused: Boolean
  )

  final case class Tape(
      from: FloorView.Id,
      to: FloorView.Id,
      status: FloorView.Status,
      figures: Vector[FloorArt.Figure],
      anchor: FloorLayout.Point,
      tag: Option[String],
      mark: String
  )

  def of(
      view: FloorView,
      layout: FloorLayout,
      phase: Option[Double],
      shown: Int,
      focus: Option[FloorLayout.Stop]
  ): FloorScene =
    val byId = view.nodes.map(node => node.id -> node).toMap
    val stations =
      view.nodes.flatMap(node => layout.cell(node.id).map(cell => station(node, cell, phase, shown, focus)))
    val tapes = layout.routes.flatMap(route =>
      view.lines.find(line => line.from == route.from && line.to == route.to).map { line =>
        val receiving = byId.get(line.to).fold(0)(node => Words.count(node.queued))
        val drawn = FloorArt.tape(route.points, line.status, FloorArt.halfWidth(receiving), phase)
        Tape(
          from = line.from,
          to = line.to,
          status = line.status,
          figures = drawn.figures,
          anchor = drawn.tag,
          tag = line.status match
            case FloorView.Status.Issue | FloorView.Status.Scheduled =>
              line.reason.map(reason => short(Words.of(reason)))
            case FloorView.Status.Working | FloorView.Status.Idle => None
          ,
          mark = if line.status == FloorView.Status.Issue then "!" else "◷"
        )
      }
    )
    FloorScene(layout, stations, tapes)

  def short(words: String): String = if words.length <= 34 then words else words.take(33).trim + "…"

  private def station(
      node: FloorView.Node,
      cell: FloorLayout.Cell,
      phase: Option[Double],
      shown: Int,
      focus: Option[FloorLayout.Stop]
  ): Station =
    val running = Words.count(node.running)
    val queued = Words.count(node.queued)
    val active = running > 0
    val drawing = FloorArt.building(
      FloorArt.Look(
        building = node.building,
        models = Words.flag(node.models),
        active = active,
        waiting = queued > 0,
        autopilot = node.decider.contains(FloorView.Decider.Autopilot),
        count = queued,
        phase = if active then phase else None
      )
    )
    val cards = node.cards.take(shown.max(0)).map(card => short(Words.of(card.label)))
    Station(
      id = node.id,
      cell = cell,
      family = node.family,
      active = active,
      drawing = drawing,
      flag = FloorArt.flag(node.status, drawing.roof),
      cards = cards,
      more = Option.when(queued > cards.size && cards.nonEmpty)(s"+${queued - cards.size}"),
      label = Words.of(node.label),
      sign = Words.of(node.sign),
      focused = focus.contains(FloorLayout.Stop.Station(node.id))
    )

  private object Words extends Newtype[String, Pure]:
    def of(text: FloorView.Text): String = unwrap(lift.carried(text))
    def count(value: FloorView.Count): Int = Numbers.of(value)
    def flag(value: FloorView.Flag): Boolean = Flags.of(value)

  private object Numbers extends Newtype[Int, Pure]:
    def of(value: FloorView.Count): Int = unwrap(lift.carried(value))

  private object Flags extends Newtype[Boolean, Pure]:
    def of(value: FloorView.Flag): Boolean = unwrap(lift.carried(value))
