package com.histmersion
package domain.research.stored

import domain.research.articles.Slug
import domain.research.articles.review.Ledger
import domain.research.workflows.{ReviewArticle, ReviewPanel}
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named

final private[research] case class StartedRow(
    slug: Slug,
    entries: Option[Vector[LedgerStored.Entry]],
    lessons: Option[Vector[LedgerStored.Lesson]],
    task: Option[Ledger.Task],
    loop: Option[StartedRow.Loop]
) derives KindlingsJsonValueCodec:
  def started: Option[ReviewArticle.Started] =
    LedgerStored(slug, entries, lessons, task).ledger.map(ReviewArticle.Started(_, loop.map(_.loop)))

private[research] object StartedRow:
  enum Panel derives KindlingsJsonValueCodec, CanEqual:
    @named("clear") case Clear
    @named("always") case Always
    @named("never") case Never

  object Panel:
    def of(panel: ReviewArticle.FinalPanel): Panel = panel match
      case ReviewArticle.FinalPanel.Clear  => Panel.Clear
      case ReviewArticle.FinalPanel.Always => Panel.Always
      case ReviewArticle.FinalPanel.Never  => Panel.Never

    def read(panel: Panel): ReviewArticle.FinalPanel = panel match
      case Panel.Clear  => ReviewArticle.FinalPanel.Clear
      case Panel.Always => ReviewArticle.FinalPanel.Always
      case Panel.Never  => ReviewArticle.FinalPanel.Never

  final case class Loop(rounds: Ledger.Round, finalPanel: Panel, minRatio: ReviewPanel.MinRatio)
      derives KindlingsJsonValueCodec:
    def loop: ReviewArticle.Loop = ReviewArticle.Loop(rounds, Panel.read(finalPanel), minRatio)

  object Loop:
    def of(loop: ReviewArticle.Loop): Loop = Loop(loop.rounds, Panel.of(loop.finalPanel), loop.minRatio)

  def started(document: String): Option[ReviewArticle.Started] =
    try Option(readFromString[StartedRow](document)).flatMap(_.started)
    catch case _: JsonReaderException => None

  def written(started: ReviewArticle.Started): String =
    val ledger = LedgerStored.of(started.ledger)
    writeToString(StartedRow(ledger.slug, ledger.entries, ledger.lessons, ledger.task, started.loop.map(Loop.of)))
