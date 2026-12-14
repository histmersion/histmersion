package com.histmersion
package domain.automation.worklists

import domain.automation.subjects.Subject
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.backup.Backup
import util.data.exchange.Bundle
import util.database.SharedTransactor

import io.github.iltotore.iron.constraint.any.Pure

trait MergeFollowUps:
  def record(input: MergeFollowUps.Input)(using Creator): Either[Problems, MergeFollowUps.Recorded]

object MergeFollowUps:
  sealed trait Merge
  type Label = Label.T
  object Label extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[MergeFollowUps] def count(value: Count): Int = unwrap(value)

  final case class Input(
      from: Label,
      bundle: Id[Bundle],
      merge: Id[Merge],
      sourcesMerged: Count,
      sourcesNew: Count,
      reviews: Vector[Subject],
      backup: Backup.File
  )
  final case class Recorded(reviews: Vector[Subject], log: QueueItem.Id)

  def apply(queue: QueueService, shared: SharedTransactor): MergeFollowUps = Implementation(queue, shared)

  final private class Implementation(queue: QueueService, shared: SharedTransactor) extends MergeFollowUps:
    def record(input: Input)(using Creator): Either[Problems, Recorded] = shared.atomically {
      val by = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
      val reviews = input.reviews.map(slug =>
        queue.add(
          QueueItem.Add(
            QueueItem.List.Tasks,
            Text.review(input, slug),
            Some(QueueItem.Topic("merge")),
            Some(QueueItem.Reason("`merge apply` changed the article; a merged text is not reviewed"))
          )
        )(using by)
      )
      reviews.collectFirst { case Left(problems) => problems } match
        case Some(problems) => Left(problems)
        case None           =>
          queue
            .add(QueueItem.Add(QueueItem.List.Log, Text.log(input), Some(QueueItem.Topic("merge")), None))(using by)
            .map(log => Recorded(input.reviews, log.id))
    }

  private object Text extends Newtype[String, Pure]:
    def review(input: Input, slug: Subject): QueueItem.Text = QueueItem.Text.lift.carried(
      carry(
        s"/review-article ${unwrap(lift.carried(slug))} --fix — merged with ${unwrap(lift.carried(input.from))}'s (merge ${input.merge.toString.take(8)})"
      )
    )
    def log(input: Input): QueueItem.Text =
      val sources = Count.count(input.sourcesMerged)
      val articles = input.reviews.size
      QueueItem.Text.lift.carried(
        carry(
          s"Merged the bundle of ${unwrap(lift.carried(input.from))} (${input.bundle.toString.take(8)}…) as merge ${input.merge.toString.take(8)}: " +
            s"$sources ${if sources == 1 then "source" else "sources"} merged, ${Count.count(input.sourcesNew)} new, " +
            s"$articles ${if articles == 1 then "article" else "articles"} to review; backup ${unwrap(lift.carried(input.backup))}"
        )
      )
