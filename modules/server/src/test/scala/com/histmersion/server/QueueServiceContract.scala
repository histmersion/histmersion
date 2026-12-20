package com.histmersion
package server

import domain.automation.subjects.Goal
import domain.automation.worklists.{QueueFile, QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.Bundle
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

abstract class QueueServiceContract extends FunSuite:
  import QueueServiceContract.*

  protected def withQueues[A](use: QueueService => A): A

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("an addition no caller names is the person's on its surface; a log item without a topic joins today's entry"):
    withQueues { queues =>
      val task = written(queues.addition(adding(QueueItem.List.Tasks, QueueItem.Text("Fixture task")))(using rest))
      assertEquals(task.id, QueueItem.Id(1))
      assertEquals(task.mark.creator, Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)))
      assertEquals(task.actor, Some(QueueItem.Actor.Person))
      assertEquals(task.topic, None)
      assertEquals(task.createdAt, Bundle.Time.now(TestComposition.clock))
      val line = written(queues.addition(adding(QueueItem.List.Log, QueueItem.Text("did it")))(using automated))
      assertEquals(line.topic, Some(QueueItem.Topic.day(TestComposition.clock)))
      assertEquals(line.actor, Some(QueueItem.Actor.Agents))
      assertEquals(line.mark.creator, automated)
      val blank = queues.addition(adding(QueueItem.List.Tasks, QueueItem.Text("  ")))(using rest)
      assertEquals(blank, Left(NonEmptyVector.one(QueueItem.Refused.BlankText)))
      assertEquals(written(queues.listed(QueueItem.List.Tasks)).map(_.id), Vector(QueueItem.Id(1)))
    }

  test("done stamps the completion once, reopening clears it; an empty topic clears and a delete answers the item"):
    withQueues { queues =>
      val added = written(
        queues.addition(
          adding(QueueItem.List.Tasks, QueueItem.Text("Measure"))
            .modify(_.topic)
            .setTo(Some(QueueItem.Topic("walls")))
            .modify(_.goal)
            .setTo(Some(Goal.Slug("zq-goal")))
        )(using rest)
      )
      val done = written(queues.patched(added.id, patching(status = Some(QueueItem.Status.Done)))(using rest))
      assertEquals(done.doneAt, Some(Bundle.Time.now(TestComposition.clock)))
      val cleared = written(
        queues.patched(
          added.id,
          patching(
            topic = Some(None),
            goal = Some(None),
            closedJob = Some(Some(QueueItem.Job("run-1"))),
            actor = Some(QueueItem.Actor.Agents)
          )
        )(using rest)
      )
      assertEquals(cleared.topic, None)
      assertEquals(cleared.goal, None)
      assertEquals(cleared.closedJob, Some(QueueItem.Job("run-1")))
      assertEquals(cleared.actor, Some(QueueItem.Actor.Agents))
      assertEquals(cleared.doneAt, done.doneAt)
      val reopened = written(queues.patched(added.id, patching(status = Some(QueueItem.Status.Open)))(using rest))
      assertEquals(reopened.doneAt, None)
      assertEquals(reopened.closedJob, None)
      val blank = queues.patched(added.id, patching(text = Some(QueueItem.Text(" "))))(using rest)
      assertEquals(blank, Left(NonEmptyVector.one(QueueItem.Refused.BlankText)))
      assertEquals(written(queues.removed(added.id)(using rest)), reopened)
      assertEquals(queues.removed(added.id)(using rest), Left(NonEmptyVector.one(QueueItem.Refused.Missing(added.id))))
      assertEquals(
        queues.patched(added.id, patching(status = Some(QueueItem.Status.Done)))(using rest),
        Left(NonEmptyVector.one(QueueItem.Refused.Missing(added.id)))
      )
    }

  test("a list's scopes: open items, every item, a goal's own and linked items, a job's items, by id"):
    withQueues { queues =>
      val first = written(
        queues.addition(
          adding(QueueItem.List.Tasks, QueueItem.Text("own")).modify(_.goal).setTo(Some(Goal.Slug("zq-goal")))
        )(using rest)
      )
      val second = written(
        queues.addition(
          adding(QueueItem.List.Tasks, QueueItem.Text("linked"))
            .modify(_.status)
            .setTo(QueueItem.Status.Done)
            .modify(_.job)
            .setTo(Some(QueueItem.Job("run-2")))
        )(using rest)
      )
      val note = written(
        queues.addition(
          adding(QueueItem.List.Tasks, QueueItem.Text("prose")).modify(_.status).setTo(QueueItem.Status.Note)
        )(using rest)
      )
      val _ = written(queues.addition(adding(QueueItem.List.Log, QueueItem.Text("elsewhere")))(using rest))
      def ids(scope: QueueItem.Scope): Vector[QueueItem.Id] =
        written(queues.scoped(QueueItem.List.Tasks, scope)).map(_.id)
      assertEquals(ids(QueueItem.Scope.Listed(QueueItem.Breadth.Open)), Vector(first.id))
      assertEquals(ids(QueueItem.Scope.Listed(QueueItem.Breadth.All)), Vector(first.id, second.id, note.id))
      val linked = Vector(QueueItem.Text("2"), QueueItem.Text("3"))
      assertEquals(ids(QueueItem.Scope.ForGoal(Goal.Slug("zq-goal"), linked, QueueItem.Breadth.Open)), Vector(first.id))
      assertEquals(
        ids(QueueItem.Scope.ForGoal(Goal.Slug("zq-goal"), linked, QueueItem.Breadth.All)),
        Vector(first.id, second.id)
      )
      assertEquals(ids(QueueItem.Scope.ForJob(QueueItem.Job("run-2"))), Vector(second.id))
    }

  test("closing twice keeps the first completion, notes leave open work, and every patch advances the revision"):
    withQueues { queues =>
      val first = written(queues.addition(adding(QueueItem.List.Tasks, QueueItem.Text("One task")))(using rest))
      val done = written(queues.patched(first.id, patching(status = Some(QueueItem.Status.Done)))(using rest))
      val again = written(queues.patched(first.id, patching(status = Some(QueueItem.Status.Done)))(using rest))
      assertEquals(again.doneAt, done.doneAt)
      assert(summon[Ordering[Bundle.Time]].gt(done.mark.updated, first.mark.updated))
      assert(summon[Ordering[Bundle.Time]].gt(again.mark.updated, done.mark.updated))
      val note = written(queues.patched(first.id, patching(status = Some(QueueItem.Status.Note)))(using rest))
      assertEquals(note.doneAt, None)
      assertEquals(note.closedJob, None)
      assertEquals(
        written(queues.scoped(QueueItem.List.Tasks, QueueItem.Scope.Listed(QueueItem.Breadth.Open))),
        Vector.empty
      )
      assertEquals(
        written(queues.scoped(QueueItem.List.Tasks, QueueItem.Scope.ForJob(QueueItem.Job("none")))),
        Vector.empty
      )
      assertEquals(written(queues.listed(QueueItem.List.Tasks)), Vector(note))
    }

  test("replace is a content fixpoint, merge appends prose and tasks, and another list is untouched"):
    withQueues { queues =>
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      given Creator = rest
      val text = "# Tasks\n\nPreamble.\n\n---\n\n## Reading\n- [ ] read\n- [x] wrote\n\nProse.\n"
      val parsed = QueueFile.parsed(QueueItem.List.Tasks, File.text(text))
      val log = written(queues.addition(adding(QueueItem.List.Log, QueueItem.Text("Keep me"))))
      val first = written(queues.replace(parsed, QueueFile.Mode.Replace))
      val canonical = QueueFile.of(QueueItem.List.Tasks, written(queues.listed(QueueItem.List.Tasks))).text
      val second = written(queues.replace(parsed, QueueFile.Mode.Replace))
      assertEquals(second.items, first.items)
      assertEquals(second.notes, first.notes)
      assertEquals(QueueFile.of(QueueItem.List.Tasks, written(queues.listed(QueueItem.List.Tasks))).text, canonical)
      val before = written(queues.listed(QueueItem.List.Tasks))
      val merged = written(queues.replace(parsed, QueueFile.Mode.Merge))
      assertEquals(merged.replaced, QueueFile.Count(0))
      val after = written(queues.listed(QueueItem.List.Tasks))
      assertEquals(after.take(before.size), before)
      assertEquals(after.drop(before.size).map(_.status), before.map(_.status))
      assertEquals(after.drop(before.size).map(_.text), before.map(_.text))
      assertEquals(after.map(_.id).distinct.size, after.size)
      assertEquals(after.map(_.id), after.map(_.id).sorted)
      assertEquals(written(queues.listed(QueueItem.List.Log)), Vector(log))
    }

object QueueServiceContract:
  private object File extends Newtype[String, Pure]:
    def text(value: String): QueueFile.Text = QueueFile.Text.lift.carried(carry(value))

  def rest: Creator = Creator.Unattributed(Creator.Surface.Rest)

  def automated: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("histmersion")),
    Creator.Part.Known(Creator.Workflow("worklog")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Rest)
  )

  def adding(list: QueueItem.List, text: QueueItem.Text): QueueItem.Addition =
    QueueItem.Addition(
      list = list,
      text = text,
      topic = None,
      status = QueueItem.Status.Open,
      reason = None,
      createdAt = None,
      goal = None,
      job = None
    )

  def patching(
      status: Option[QueueItem.Status] = None,
      text: Option[QueueItem.Text] = None,
      topic: Option[Option[QueueItem.Topic]] = None,
      goal: Option[Option[Goal.Slug]] = None,
      closedJob: Option[Option[QueueItem.Job]] = None,
      actor: Option[QueueItem.Actor] = None
  ): QueueItem.Patch =
    QueueItem.Patch(
      status = status,
      text = text,
      topic = topic,
      reason = None,
      goal = goal,
      closedJob = closedJob,
      actor = actor
    )
