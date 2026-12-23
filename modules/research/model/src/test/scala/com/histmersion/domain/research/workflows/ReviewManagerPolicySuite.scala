package com.histmersion
package domain.research.workflows

import domain.automation.managers.Manager
import domain.research.articles.Slug
import domain.research.workflows.ReviewManagerPolicy.{Churn, Count, Facts, Marks, Next, RunMark, Staleness, Switch}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class ReviewManagerPolicySuite extends FunSuite:
  private val settings = ReviewManagerPolicy.Settings(
    maxRuns = Count(2),
    rounds = Count(3),
    maxRunsPerArticle = Count(3),
    noProgressRuns = Count(2),
    reopenLimit = Count(2),
    cooldownMinutes = Count(30),
    lowWater = Count(2),
    refillBatch = Count(10),
    staleAfterDays = Count(90),
    staleScanMinutes = Count(60),
    inferFilter = Switch(literal = true),
    extendMinNew = Count(0),
    extendCooldownDays = Count(14),
    roundsCap = Count(5)
  )
  private val slug = Slug("walls-of-rome")
  private val runOne = RunMark.Run("run-1")
  private val runTwo = RunMark.Run("run-2")
  private val runThree = RunMark.Run("run-3")

  private def facts(majors: Count): Facts = Facts.none.modify(_.openMajors).setTo(majors)

  private def kept(next: Next): Marks = next match
    case Next.Done(_, marks)     => marks
    case Next.Again(_, marks, _) => marks
    case Next.Stop(_, _, marks)  => marks

  private def shape(next: Next): ReviewManagerPolicySuite.Shape = next match
    case Next.Done(_, _)     => ReviewManagerPolicySuite.Shape.Done
    case Next.Again(_, _, _) => ReviewManagerPolicySuite.Shape.Again
    case Next.Stop(_, _, _)  => ReviewManagerPolicySuite.Shape.Stop

  private def evaluated(attempts: Count, marks: Marks, run: RunMark.Run, found: Facts): Next =
    ReviewManagerPolicy.evaluated(settings, slug, attempts, marks, run, found)

  test("a manager's rounds stay within 1 and agents.review.rounds-cap"):
    def rounds(asked: Option[Manager.Config.Count]): Count =
      ReviewManagerPolicy.effective(settings, Manager.Config.empty.modify(_.rounds).setTo(asked)).rounds
    assertEquals(rounds(None), Count(3))
    assertEquals(rounds(Some(Manager.Config.Count(4))), Count(4))
    assertEquals(rounds(Some(Manager.Config.Count(9))), Count(5))
    assertEquals(rounds(Some(Manager.Config.Count(0))), Count(1))
    assertEquals(ReviewManagerPolicy.effective(settings, Manager.Config.empty).roundsCap, Count(5))

  test("no open MAJOR converges,and every evaluation appends exactly one mark and clears the start counts"):
    val started = Marks.empty.modify(_.before).setTo(Some(Count(4))).modify(_.pairsBefore).setTo(Some(Count(2)))
    val next = evaluated(Count(1), started, runOne, facts(Count(0)))
    assertEquals(shape(next), ReviewManagerPolicySuite.Shape.Done)
    assertEquals(
      kept(next).history.map(mark => (mark.before, mark.after, mark.pairsBefore)),
      Vector((Some(Count(4)), Count(0), Some(Count(2))))
    )
    assertEquals((kept(next).before, kept(next).pairsBefore), (None, None))

  test("open MAJORs below every limit go again after the cooldown; a run at max-runs-per-article stops with a task"):
    val again = evaluated(Count(1), Marks.empty, runOne, facts(Count(3)))
    val cooldown = again match
      case Next.Again(after, _, _)              => after
      case Next.Done(_, _) | Next.Stop(_, _, _) => None
    assertEquals(cooldown, Some(Duration.ofMinutes(30)))
    evaluated(Count(3), Marks.empty, runThree, facts(Count(3))) match
      case Next.Stop(_, task, _)                 => assert(s"$task".contains("[[walls-of-rome]]"))
      case Next.Done(_, _) | Next.Again(_, _, _) => fail("not stopped")

  test("escalation and the reopen limit stop before max-runs-per-article"):
    val escalated = facts(Count(1)).modify(_.escalated).setTo(Count(1))
    val reopened = facts(Count(1)).modify(_.maxReopened).setTo(Count(2))
    Vector(escalated, reopened).foreach(found =>
      assertEquals(shape(evaluated(Count(1), Marks.empty, runOne, found)), ReviewManagerPolicySuite.Shape.Stop)
    )

  test("no progress over the window stops; progress does not; churn stops only while the open pairs stall"):
    val opened = evaluated(Count(1), Marks.empty.modify(_.before).setTo(Some(Count(3))), runOne, facts(Count(3)))
    val restart = kept(opened).modify(_.before).setTo(Some(Count(3)))
    assertEquals(shape(evaluated(Count(2), restart, runTwo, facts(Count(3)))), ReviewManagerPolicySuite.Shape.Stop)
    assertEquals(shape(evaluated(Count(2), restart, runTwo, facts(Count(2)))), ReviewManagerPolicySuite.Shape.Again)
    def churn(pairs: Count): Facts =
      facts(Count(2)).modify(_.churn).setTo(Churn.Churn).modify(_.openPairs).setTo(Some(pairs))
    val first = evaluated(Count(1), Marks.empty.modify(_.pairsBefore).setTo(Some(Count(5))), runOne, churn(Count(4)))
    val shrinking = kept(first).modify(_.pairsBefore).setTo(Some(Count(4)))
    assertEquals(shape(evaluated(Count(2), shrinking, runTwo, churn(Count(3)))), ReviewManagerPolicySuite.Shape.Again)
    val stalled = kept(first).modify(_.pairsBefore).setTo(Some(Count(5)))
    assertEquals(shape(evaluated(Count(2), stalled, runTwo, churn(Count(5)))), ReviewManagerPolicySuite.Shape.Stop)

  test("the selection takes majors, then never reviewed, then stale, at most the batch, one item per article"):
    val a = Slug("a-article")
    val b = Slug("b-article")
    val c = Slug("c-article")
    val picks = ReviewManagerPolicy.select(
      majors = Vector(a -> Count(2)),
      unreviewed = Vector(a, b),
      stale = Vector(c -> Staleness.Old(Count(90))),
      batch = Count(2),
      infer = Switch(literal = false),
      filtered = Set(a, b, c),
      inferredBefore = Set.empty
    )
    assertEquals(
      picks.map(pick => (pick.target, pick.priority)),
      Vector(a -> Manager.Item.Priority(1), b -> Manager.Item.Priority(0))
    )
    def unfiltered(inferredBefore: Set[Slug]): Vector[Manager.Item.Priority] =
      ReviewManagerPolicy
        .select(
          majors = Vector.empty,
          unreviewed = Vector(b),
          stale = Vector.empty,
          batch = Count(5),
          infer = Switch(literal = true),
          filtered = Set.empty,
          inferredBefore = inferredBefore
        )
        .map(_.priority)
    assertEquals(unfiltered(Set.empty).size, 2)
    assertEquals(unfiltered(Set(b)).size, 1)

  test("a converged article is stale once its days pass or its filter gains sources; 0 days never"):
    val converged = Manager.Time.at(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC))
    val soon = Manager.Time.after(converged, Duration.ofDays(10))
    val late = Manager.Time.after(converged, Duration.ofDays(91))
    def stale(now: Manager.Time, days: Count, before: Option[Count], after: Option[Count]): Option[Staleness] =
      ReviewManagerPolicy.staleness(converged = converged, now = now, days = days, hitsThen = before, hitsNow = after)
    assertEquals(stale(now = soon, days = Count(90), before = None, after = None), None)
    assertEquals(stale(now = late, days = Count(90), before = None, after = None), Some(Staleness.Old(Count(90))))
    assertEquals(
      stale(now = soon, days = Count(90), before = Some(Count(4)), after = Some(Count(6))),
      Some(Staleness.Gained(converged = Count(4), now = Count(6)))
    )
    assertEquals(stale(now = late, days = Count(0), before = Some(Count(4)), after = Some(Count(6))), None)

object ReviewManagerPolicySuite:
  enum Shape derives CanEqual:
    case Done, Again, Stop
