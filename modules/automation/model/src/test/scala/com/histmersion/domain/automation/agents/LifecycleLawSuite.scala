package com.histmersion
package domain.automation.agents

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import scala.annotation.tailrec
import scala.util.Random

final class LifecycleLawSuite extends FunSuite:
  import LifecycleLawSuite.*

  test("the run table is master's Run.State.next, edge for edge"):
    val edges = for
      from <- RunState.values.toVector
      to <- RunState.values.toVector
      if RunState.allows(from = from, to = to)
    yield (from, to)
    assertEquals(edges.toSet, MasterRunEdges)

  test("law: a terminal run state has no exit, and every state is reachable from queued"):
    RunState.values.foreach { from =>
      if RunState.terminal(from) then
        assert(RunState.values.forall(to => !RunState.allows(from = from, to = to)), from.toString)
    }
    assertEquals(reached(Set(RunState.Queued)), RunState.values.toSet)

  test("law: a compare-and-set moves only from the expected state along an allowed edge"):
    for
      current <- RunState.values
      expected <- RunState.values
      to <- RunState.values
    do
      val moved = RunState.moved(current = current, expected = expected, to = to)
      assertEquals(
        moved.isDefined,
        current == expected && RunState.allows(from = current, to = to),
        (current, expected, to)
      )
      assert(moved.forall(_ == to))

  test("law: a run's wire word reads back as the same state, and no other word reads"):
    RunState.values.foreach(state => assertEquals(RunState.parsed(state.wire), Some(state)))
    assertEquals(RunState.parsed(RunState.Wire("Queued")), None)
    StepState.values.foreach(state =>
      assertEquals(StepState.wire(state).flatMap(StepState.parsed), Option.when(state != StepState.Pending)(state))
    )

  test("law: a step finishes once; a failed step may be tried again, a done one never"):
    for
      current <- StepState.values
      to <- StepState.values
    do
      if current == StepState.Done then assert(!StepState.allows(from = current, to = to))
      assertEquals(
        StepState.moved(current = current, expected = current, to = to).isDefined,
        StepState.allows(from = current, to = to)
      )
    assert(StepState.allows(from = StepState.Failed, to = StepState.Pending))

  test("law: attempts count up across a resume, and a step is tried at most 1 + max-retries times"):
    val random = Random(20261220L)
    (1 to 2000).foreach { _ =>
      val retries = Counted.retries(random.nextInt(6))
      val tried = triedUntilDone(StepState.Attempt.none, retries, failing = random.nextInt(10))
      assert(tried.sliding(2).forall(pair => pair.size < 2 || Ordering[StepState.Attempt].lt(pair(0), pair(1))))
      assert(tried.size <= 1 + StepState.MaxRetries.count(retries), tried.toString)
    }

  test("law: replay reuses only a finished checkpoint of the same name that reads back"):
    val random = Random(20261221L)
    (1 to 5000).foreach { _ =>
      val found = Option.when(random.nextInt(5) > 0)(
        Checkpoint(
          Counted.seq(1 + random.nextInt(3)),
          Written.name(Names(random.nextInt(Names.size))),
          StepState.values(random.nextInt(StepState.values.length)),
          Written.output(if random.nextBoolean() then "7" else "seven")
        )
      )
      val asked = Written.name(Names(random.nextInt(Names.size)))
      Checkpoint.replayed(found, asked)(number) match
        case Checkpoint.Verdict.Reuse(value) =>
          assert(found.exists(record => record.state == StepState.Done && record.name == asked), found.toString)
          assertEquals(value, 7)
        case Checkpoint.Verdict.Reordered(recorded, wanted) =>
          assert(found.exists(record => record.state == StepState.Done && record.name == recorded))
          assertEquals(wanted, asked)
          assert(recorded != asked)
        case Checkpoint.Verdict.Unreadable(name, _) =>
          assert(found.exists(record => record.state == StepState.Done && record.name == asked))
          assertEquals(name, asked)
        case Checkpoint.Verdict.Fresh =>
          assert(found.forall(_.state != StepState.Done), found.toString)
    }

  test("law: a checkpointed step resumed after a crash gives the same result and is not run again"):
    val random = Random(20261222L)
    (1 to 500).foreach { _ =>
      val steps = Vector.tabulate(1 + random.nextInt(8))(index => Written.name(s"step-$index"))
      val crashAt = random.nextInt(steps.size + 1)
      val first = Journal.empty.ran(steps, crashAt)
      val resumed = first.journal.ran(steps, steps.size)
      val whole = Journal.empty.ran(steps, steps.size)
      assertEquals(resumed.results, whole.results)
      assertEquals(first.calls + resumed.calls, steps.size, (crashAt, steps.size))
    }

  test("law: parallel steps are numbered in program order, whichever finishes first, and a resume lines them up"):
    val random = Random(20261223L)
    (1 to 500).foreach { _ =>
      val next = Counted.seq(1 + random.nextInt(20))
      val count = random.nextInt(6)
      val seqs = Checkpoint.Seq.reserved(next, count)
      assertEquals(seqs.size, count)
      assertEquals(seqs.headOption.getOrElse(next), next)
      assert(seqs.sliding(2).forall(pair => pair.size < 2 || pair(1) == Checkpoint.Seq.after(pair(0))))
      val finished = random.shuffle(seqs).take(random.nextInt(count + 1)).toSet
      val again = Checkpoint.Seq.reserved(next, count)
      assertEquals(again, seqs)
      assertEquals(again.filterNot(finished).toSet, seqs.toSet -- finished)
    }

object LifecycleLawSuite:
  private object Counted extends Newtype[Int, Pure]:
    def seq(number: Int): Checkpoint.Seq = Checkpoint.Seq.lift.carried(carry(number))
    def retries(number: Int): StepState.MaxRetries = StepState.MaxRetries.lift.carried(carry(number))

  private object Written extends Newtype[String, Pure]:
    def name(text: String): Checkpoint.Name = Checkpoint.Name.lift.carried(carry(text))
    def output(text: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(text))

  def MasterRunEdges: Set[(RunState, RunState)] = Set(
    RunState.Queued -> RunState.Running,
    RunState.Queued -> RunState.Cancelled,
    RunState.Queued -> RunState.Paused,
    RunState.Running -> RunState.Done,
    RunState.Running -> RunState.Failed,
    RunState.Running -> RunState.Paused,
    RunState.Running -> RunState.Cancelled,
    RunState.Running -> RunState.Waiting,
    RunState.Paused -> RunState.Queued,
    RunState.Paused -> RunState.Cancelled,
    RunState.Waiting -> RunState.Queued,
    RunState.Waiting -> RunState.Cancelled
  )

  def Names: Vector[String] = Vector("draft", "critique", "fix")

  def number(output: Checkpoint.Output): Either[Checkpoint.Output, Int] =
    Checkpoint.Output.text(output).toIntOption.toRight(output)

  @tailrec def reached(found: Set[RunState]): Set[RunState] =
    val more = found ++ found.flatMap(from => RunState.values.filter(to => RunState.allows(from = from, to = to)))
    if more == found then found else reached(more)

  def triedUntilDone(
      recorded: StepState.Attempt,
      retries: StepState.MaxRetries,
      failing: Int
  ): Vector[StepState.Attempt] =
    @tailrec def loop(last: StepState.Attempt, tried: Vector[StepState.Attempt]): Vector[StepState.Attempt] =
      val attempt = StepState.Attempt.next(last)
      val all = tried :+ attempt
      if all.size > failing || !StepState.Attempt.retries(attempt, retries) then all else loop(attempt, all)
    loop(recorded, Vector.empty)

  final case class Journal(records: Map[Checkpoint.Seq, Checkpoint]):
    def ran(steps: Vector[Checkpoint.Name], crashAt: Int): Journal.Ran =
      @tailrec def loop(
          rest: List[(Checkpoint.Name, Int)],
          journal: Journal,
          results: Vector[Int],
          calls: Int
      ): Journal.Ran =
        rest match
          case Nil                                 => Journal.Ran(journal, results, calls)
          case (_, index) :: _ if index >= crashAt => Journal.Ran(journal, results, calls)
          case (name, index) :: later              =>
            val seq = Counted.seq(index + 1)
            Checkpoint.replayed(journal.records.get(seq), name)(number) match
              case Checkpoint.Verdict.Reuse(value) => loop(later, journal, results :+ value, calls)
              case Checkpoint.Verdict.Fresh | Checkpoint.Verdict.Reordered(_, _) |
                  Checkpoint.Verdict.Unreadable(_, _) =>
                val value = (index + 1) * 7
                val record = Checkpoint(seq, name, StepState.Done, Written.output(value.toString))
                loop(later, Journal(journal.records.updated(seq, record)), results :+ value, calls + 1)
      loop(steps.toList.zipWithIndex, this, Vector.empty, 0)

  object Journal:
    def empty: Journal = Journal(Map.empty)
    final case class Ran(journal: Journal, results: Vector[Int], calls: Int)
