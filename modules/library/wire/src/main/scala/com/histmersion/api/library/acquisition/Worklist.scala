package com.histmersion
package api.library.acquisition

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant
import java.time.temporal.ChronoUnit

final case class Worklist(
    id: Worklist.Id,
    list: Worklist.Name,
    text: Worklist.Text,
    topic: Option[Worklist.Topic],
    status: Worklist.Status,
    reason: Option[Worklist.Reason],
    createdAt: Option[Worklist.At],
    doneAt: Option[Worklist.At],
    goal: Option[Worklist.Goal],
    createdBy: Option[Worklist.Job],
    closedBy: Option[Worklist.Job],
    creator: Option[Worklist.Creation],
    actor: Option[Worklist.Actor]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Worklist:
  type Id = Id.T
  object Id extends Newtype[Int, Pure]
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]
  type Status = Status.T
  object Status extends Newtype[String, Pure]
  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    def checked(history: Vector[Research.Attempt]): Option[Reason] = history.headOption.map { last =>
      val result = last.outcome match
        case Research.Outcome.Closed(citekey) => s"in the corpus with its original as [[${citekey.shown}]] — closed"
        case Research.Outcome.Fetched(source) =>
          s"a legal copy found (${source.shown}) — converting; the item closes once it is stored"
        case Research.Outcome.NoCopy =>
          "no legal copy (" + last.answers
            .map(a => s"${a.fetcher.shown}${a.standing.note}: ${a.why.text.shown}")
            .mkString("; ") + ")"
        case Research.Outcome.Failed(why)                 => "failed: " + why.toVector.map(_.text.shown).mkString("; ")
        case Research.Outcome.OldCheck(note, _)           => note.fold("old check")(_.shown)
        case found @ Research.Outcome.Unreadable(_, _, _) => Research.Outcome.unreadable(found)
      last.outcome match
        case Research.Outcome.OldCheck(Some(note), _) => note
        case Research.Outcome.Closed(_) | Research.Outcome.Fetched(_) | Research.Outcome.NoCopy |
            Research.Outcome.Failed(_) | Research.Outcome.OldCheck(None, _) | Research.Outcome.Unreadable(_, _, _) =>
          carry((s"checked ${last.at.shown.take(10)}: $result").take(500))
    }
  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def seconds(at: At): At = carry(unwrap(at).truncatedTo(ChronoUnit.SECONDS))
    def dayAfter(at: At): At = carry(unwrap(at).plus(1L, ChronoUnit.DAYS))
  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]
  type Job = Job.T
  object Job extends Newtype[String, Pure]
  type Actor = Actor.T
  object Actor extends Newtype[String, Pure]
  type All = All.T
  object All extends Newtype[Boolean, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  final case class Creation(
      kind: Label,
      surface: Option[Label],
      plugin: Option[Label],
      workflow: Option[Label],
      agent: Option[Agent],
      job: Option[Job]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Agent(kind: Label, definition: Option[Label], provider: Option[Label], model: Option[Label])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class New(
      text: Text,
      topic: Option[Topic],
      status: Option[Status],
      reason: Option[Reason],
      createdAt: Option[At],
      goal: Option[Goal],
      job: Option[Job]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Listed(
      list: Name,
      items: Vector[Worklist],
      checks: Vector[Check],
      goals: Vector[GoalRef],
      older: Option[Id]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Check(item: Id, checkedAt: At, outcome: Status, reason: Reason, checks: Tries)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  object Check:
    def of(item: Id, history: Vector[Research.Attempt], tries: Tries): Option[Check] =
      history.headOption.zip(Reason.checked(history)).map { (last, reason) =>
        val status = last.outcome match
          case Research.Outcome.Closed(_)           => Status("closed")
          case Research.Outcome.Fetched(_)          => Status("fetched")
          case Research.Outcome.NoCopy              => Status("no-copy")
          case Research.Outcome.Failed(_)           => Status("failed")
          case Research.Outcome.OldCheck(_, _)      => Status("legacy")
          case Research.Outcome.Unreadable(_, _, _) => Status("unreadable")
        Check(item, last.at, status, reason, tries)
      }

  type Tries = Tries.T
  object Tries extends Newtype[Int, Pure]
  final case class GoalRef(item: Id, goals: Vector[GoalName]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class GoalName(slug: Goal, title: Label) derives KindlingsJsonValueCodec, KindlingsSchema
