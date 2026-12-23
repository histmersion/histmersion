package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.ApprovalService
import domain.automation.managers.{Cron, Manager}
import domain.automation.subjects.Goal
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Duration, Instant}

final class AutopilotPolicyLawSuite extends FunSuite:
  import AutopilotPolicyLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  test("law: ensure applied once leaves nothing to ensure, and never resumes a person's paused goal manager"):
    holds(Prop.forAll(worlds) { world =>
      val steps = AutopilotPolicy.ensure(world.goals, world.managers, world.paused, settings)
      val after = AutopilotPolicy.applied(world.managers, steps)
      val resumedByPerson = steps
        .collect { case AutopilotPolicy.Step.Resume(id) => id }
        .exists(id => !world.paused(id) && id != AutopilotPolicy.review && id != AutopilotPolicy.enrich)
      AutopilotPolicy.ensure(world.goals, after, world.paused, settings).isEmpty && !resumedByPerson
    })

  test("law: off pauses exactly the goal managers it runs, and on again resumes exactly those"):
    holds(Prop.forAll(worlds) { world =>
      val paused = AutopilotPolicy.toPause(world.managers).toSet
      val off =
        world.managers.map(row => if paused(row.id) then row.modify(_.state).setTo(Manager.State.Paused) else row)
      val resumed = AutopilotPolicy.ensure(world.goals, off, paused, settings).collect {
        case AutopilotPolicy.Step.Resume(id) if id != AutopilotPolicy.review && id != AutopilotPolicy.enrich => id
      }
      val runs = world.managers.filter(row =>
        row.state == Manager.State.Active &&
          (row.kind == AutopilotPolicy.seedKind || row.kind == AutopilotPolicy.watchKind)
      )
      paused == runs.map(_.id).toSet && resumed.toSet == paused && resumed.size == paused.size
    })

  test("law: a finished goal gets no seeding manager, every goal a watcher"):
    holds(Prop.forAll(worlds) { world =>
      val after = AutopilotPolicy.applied(
        world.managers,
        AutopilotPolicy.ensure(world.goals, world.managers, world.paused, settings)
      )
      world.goals.forall { goal =>
        val seeded = after.exists(_.id == AutopilotPolicy.seedOf(goal.goal))
        val before = world.managers.exists(_.id == AutopilotPolicy.seedOf(goal.goal))
        after.exists(_.id == AutopilotPolicy.watchOf(goal.goal)) &&
        (seeded == (before || !AutopilotPolicy.finished(goal.status)))
      }
    })

  test("law: stagger is deterministic, keeps any other cron and spreads the macros per key"):
    val keys = (0 until 1_000).map(index => AutopilotPolicy.watchOf(Raw.goal(s"goal-$index")))
    val daily = keys.map(key => AutopilotPolicy.stagger(Raw.cron("@daily"), key))
    assertEquals(daily, keys.map(key => AutopilotPolicy.stagger(Raw.cron(" @DAILY "), key)))
    assert(daily.distinct.size >= 500, daily.distinct.size)
    keys.foreach { key =>
      Vector("@daily", "@weekly", "@monthly").foreach { macroName =>
        val staggered = AutopilotPolicy.stagger(Raw.cron(macroName), key)
        val minute = AutopilotPolicy.spread(key) % 60
        assert(Cron.parse(staggered).isRight, Raw.text(staggered))
        assert(Raw.text(staggered).startsWith(s"$minute "), Raw.text(staggered))
      }
      assertEquals(AutopilotPolicy.stagger(Raw.cron(" 5 4 * * * "), key), Raw.cron("5 4 * * *"))
    }

  test("law: advance only moves a goal forward, never to done, and stops at its fixpoint"):
    holds(Prop.forAll(goalFacts) { facts =>
      AutopilotPolicy.advance(facts) match
        case None        => true
        case Some(moved) =>
          moved.to.ordinal > facts.status.ordinal && moved.to != Goal.Status.Done &&
          AutopilotPolicy.advance(facts.modify(_.status).setTo(moved.to)).isEmpty
    })

  test("law: advance reaches reviewed only when compiled and every article and sub-goal is reviewed"):
    holds(Prop.forAll(goalFacts) { facts =>
      AutopilotPolicy
        .advance(facts)
        .forall(moved =>
          moved.to != Goal.Status.Reviewed ||
            facts.compileOpen == AutopilotPolicy.CompileOpen.Done &&
            facts.children.forall(_.ordinal >= Goal.Status.Reviewed.ordinal) &&
            (Raw.number(facts.articles) == 0 || facts.reviewed == AutopilotPolicy.Reviewed.Reviewed)
        )
    })

  test("law: depth counts the parents, stops at a cycle and never passes 64"):
    holds(Prop.forAll(Gen.choose(0, 100), Gen.oneOf(true, false)) { (levels, cycle) =>
      val parentOf = (goal: Goal.Slug) =>
        val index = Raw.slug(goal).stripPrefix("g").toInt
        if index < levels then Some(Raw.goal(s"g${index + 1}"))
        else Option.when(cycle && levels > 0)(Raw.goal("g0"))
      val depth = Raw.number(AutopilotPolicy.depth(Raw.goal("g0"), parentOf))
      depth == levels.min(64)
    })

  test("law: a goal plan opens sub-goals only above the depth limit, and stays in the day's cap"):
    holds(
      Prop.forAll(Gen.choose(0, 3), Gen.choose(0, 3), Gen.choose(0, 3), Gen.choose(0, 6), Gen.choose(0, 6)) {
        (subGoals, queries, works, depth, today) =>
          val check = GoalPlanCheck(
            subGoals = Raw.count(subGoals),
            queries = Raw.count(queries),
            works = Raw.count(works),
            depth = Raw.count(depth),
            openSubGoals = Raw.count(0)
          )
          check.verdict(
            deepest = Raw.count(3),
            today = Raw.count(today),
            cap = Raw.count(4),
            mostOpen = Raw.count(3)
          ) match
            case Ruling.Approve(_) =>
              subGoals + queries + works > 0 && (subGoals == 0 || depth < 3) && today < 4
            case Ruling.Reject(Ruling.Rejected.TooDeep(_, _, _)) => subGoals > 0 && depth >= 3
            case Ruling.Reject(_)                                => subGoals + queries + works == 0
            case Ruling.Leave(_)                                 => today >= 4
      }
    )

  test("law: the next article waits for articles in progress, an open proposal and the cooldown"):
    holds(Prop.forAll(nextFacts, Gen.choose(0, 48), Gen.choose(0, 96)) { (facts, cooldown, hoursLater) =>
      val now = Raw.at(hoursLater)
      AutopilotPolicy.nextArticle(facts, now, Raw.hours(cooldown)) match
        case AutopilotPolicy.Next.Propose(_) =>
          cooldown > 0 && facts.status != Goal.Status.Done && Raw.number(facts.articles) > 0 &&
          Raw.number(facts.unreviewed) == 0 && Raw.number(facts.compileOpen) == 0 &&
          facts.seed.contains(Manager.State.Active) &&
          facts.proposal.forall(status => Manager.Item.Status.settled(status)) &&
          facts.proposalSettled.forall(settled => Raw.hour(settled) + cooldown <= hoursLater)
        case AutopilotPolicy.Next.Wait(AutopilotPolicy.NextWait.InProgress(_, _)) =>
          Raw.number(facts.unreviewed) > 0 || Raw.number(facts.compileOpen) > 0
        case AutopilotPolicy.Next.Wait(AutopilotPolicy.NextWait.Cooling(_)) =>
          facts.proposalSettled.exists(settled => Raw.hour(settled) + cooldown > hoursLater)
        case AutopilotPolicy.Next.Wait(_) => true
    })

  test("law: housekeeping is due exactly at its period's boundary, and never with no period"):
    holds(Prop.forAll(Gen.choose(-2, 48), Gen.choose(0, 200)) { (every, start) =>
      val last = Raw.at(start)
      val boundary = Raw.atInstant(Raw.instant(start).plus(Duration.ofHours(every.max(0).toLong)))
      val justBefore = Raw.atInstant(Raw.instant(start).plus(Duration.ofHours(every.max(0).toLong)).minusNanos(1))
      val now = AutopilotPolicy.Due.Now
      if every <= 0 then
        AutopilotPolicy.due(None, Raw.hours(every), last) != now &&
        AutopilotPolicy.due(Some(last), Raw.hours(every), boundary) != now
      else
        AutopilotPolicy.due(None, Raw.hours(every), last) == now &&
        AutopilotPolicy.due(Some(last), Raw.hours(every), boundary) == now &&
        AutopilotPolicy.due(Some(last), Raw.hours(every), justBefore) != now
    })

  test("law: the ETA is the ceiling of a week's pace, none with nothing open or no pace, one day for ties"):
    holds(Prop.forAll(Gen.choose(-3, 500), Gen.choose(-3, 500)) { (open, done) =>
      val eta = AutopilotPolicy.etaDays(open = Raw.count(open), doneLastWeek = Raw.count(done)).map(Raw.dayCount)
      val tied = AutopilotPolicy
        .etaDays(open = Raw.count(open.max(1)), doneLastWeek = Raw.count(open.max(1) * 7))
        .map(Raw.dayCount)
      tied == Some(1) &&
      (if open <= 0 || done <= 0 then eta.isEmpty
       else eta == Some(((open * 7 + done - 1) / done).max(1)))
    })

  test("law: the shared ingest allowance is what is left of a positive cap, never negative"):
    holds(Prop.forAll(Gen.choose(-3, 60), Gen.choose(-3, 80)) { (cap, ingested) =>
      AutopilotPolicy
        .sharedIngestLeft(cap = Raw.count(cap), ingestedToday = Raw.count(ingested))
        .map(Raw.number) == Option.when(cap > 0)((cap - ingested.max(0)).max(0))
    })

  test("law: an extension is due for enough new sources once the cooldown has passed"):
    holds(Prop.forAll(Gen.choose(0, 20), Gen.choose(-1, 10), Gen.option(Gen.choose(0, 30)), Gen.choose(0, 40)) {
      (fresh, least, last, day) =>
        val due = AutopilotPolicy.extendDue(
          newSources = Raw.count(fresh),
          least = Raw.count(least),
          lastExtend = last.map(lastDay => Raw.at(lastDay * 24)),
          cooldown = Raw.days(7),
          now = Raw.at(day * 24)
        )
        due.isDefined == (least > 0 && fresh >= least && last.forall(lastDay => lastDay + 7 <= day))
    })

  test("law: an article plan is approved only when every slug is free, every filter reaches and the cap holds"):
    holds(Prop.forAll(planChecks, Gen.choose(0, 6), Gen.choose(0, 6)) { (check, today, cap) =>
      val least = Raw.number(check.least).max(1)
      val clean = check.articles.forall(article =>
        article.slug == ArticlePlanCheck.Availability.Free && Raw.number(article.hits) >= least
      )
      val size = check.articles.size
      check.verdict(today = Raw.count(today), cap = Raw.count(cap)) match
        case ruling @ Ruling.Approve(_) =>
          size > 0 && clean && today + size <= cap && ruling.note.exists(Raw.note(_).startsWith("autopilot: approved"))
        case ruling @ Ruling.Reject(_) => (size == 0 || !clean) && ruling.note.nonEmpty
        case ruling @ Ruling.Leave(_)  => size > 0 && clean && today + size > cap && ruling.note.isEmpty
    })

  test("law: a draft is published only with a reaching filter, no problem, a citation, a free slug and room"):
    holds(Prop.forAll(publishChecks, Gen.choose(0, 6), Gen.choose(0, 6)) { (check, today, cap) =>
      val ready = check.filter == ArticlePublishCheck.Filter.Recorded &&
        check.hits.exists(hits => Raw.number(hits) >= Raw.number(check.least)) && check.problems.isEmpty &&
        Raw.number(check.cited) > 0 &&
        (check.change == ArticlePublishCheck.Change.Update || check.slug == ArticlePlanCheck.Availability.Free)
      check.verdict(today = Raw.count(today), cap = Raw.count(cap)) match
        case Ruling.Approve(_) => ready && today < cap
        case Ruling.Reject(_)  => !ready
        case Ruling.Leave(_)   => ready && today >= cap
    })

object AutopilotPolicyLawSuite:
  final case class World(
      goals: Vector[AutopilotPolicy.GoalRow],
      managers: Vector[AutopilotPolicy.ManagerRow],
      paused: Set[Manager.Id]
  )

  def settings: AutopilotPolicy.Settings = AutopilotPolicy.Settings(
    watchCron = Cron.Text("@daily"),
    seedCron = Cron.Text("@weekly"),
    finishedWatchCron = Cron.Text("@monthly"),
    watchIngestPerDay = AutopilotPolicy.Count(5),
    extendMinNew = AutopilotPolicy.Count(3)
  )

  private def states: Gen[Manager.State] = Gen.oneOf(Manager.State.values.toSeq)
  private def statuses: Gen[Goal.Status] = Gen.oneOf(Goal.Status.values.toSeq)

  private def manager(id: Manager.Id, kind: AutopilotPolicy.ManagerRow => AutopilotPolicy.ManagerRow)(
      goal: Option[Goal.Slug]
  ): Gen[AutopilotPolicy.ManagerRow] =
    for
      state <- states
      cron <- Gen.option(Gen.const(Cron.Text("15 3 * * *")))
      ingest <- Gen.option(Gen.oneOf(AutopilotPolicy.Ingest.values.toSeq))
      planItem <- Gen.oneOf(AutopilotPolicy.PlanItem.values.toSeq)
      extend <- Gen.option(Gen.const(AutopilotPolicy.Count(2)))
    yield kind(
      AutopilotPolicy.ManagerRow(id, AutopilotPolicy.seedKind, goal, state, cron, ingest, planItem, extend)
    )

  def worlds: Gen[World] =
    for
      size <- Gen.choose(0, 5)
      goals <- Gen.sequence[Vector[AutopilotPolicy.GoalRow], AutopilotPolicy.GoalRow](
        (0 until size).map(index =>
          for
            status <- statuses
            plan <- Gen.oneOf(AutopilotPolicy.Plan.values.toSeq)
          yield AutopilotPolicy.GoalRow(Raw.goal(s"goal-$index"), status, plan)
        )
      )
      perGoal <- Gen.sequence[Vector[Vector[AutopilotPolicy.ManagerRow]], Vector[AutopilotPolicy.ManagerRow]](
        goals.map(goal =>
          for
            seed <- Gen.option(
              manager(AutopilotPolicy.seedOf(goal.goal), identity)(Some(goal.goal))
            )
            watch <- Gen.option(
              manager(AutopilotPolicy.watchOf(goal.goal), _.modify(_.kind).setTo(AutopilotPolicy.watchKind))(
                Some(goal.goal)
              )
            )
          yield seed.toVector ++ watch.toVector
        )
      )
      library <- Gen.sequence[Vector[Option[AutopilotPolicy.ManagerRow]], Option[AutopilotPolicy.ManagerRow]](
        Vector(
          AutopilotPolicy.review -> AutopilotPolicy.reviewKind,
          AutopilotPolicy.enrich -> AutopilotPolicy.enrichKind
        ).map((id, kind) => Gen.option(manager(id, _.modify(_.kind).setTo(kind))(None)))
      )
      managers = library.flatten ++ perGoal.flatten
      paused <- Gen.someOf(managers.map(_.id))
    yield World(goals, managers, paused.toSet)

  def goalFacts: Gen[AutopilotPolicy.GoalFacts] =
    for
      status <- statuses
      managed <- Gen.oneOf(AutopilotPolicy.Managed.values.toSeq)
      articles <- Gen.choose(0, 3)
      compileOpen <- Gen.oneOf(AutopilotPolicy.CompileOpen.values.toSeq)
      reviewed <- Gen.oneOf(AutopilotPolicy.Reviewed.values.toSeq)
      children <- Gen.containerOf[Vector, Goal.Status](statuses)
    yield AutopilotPolicy.GoalFacts(
      Raw.goal("goal"),
      status,
      managed,
      Raw.count(articles),
      compileOpen,
      reviewed,
      children.take(4)
    )

  def nextFacts: Gen[AutopilotPolicy.NextFacts] =
    for
      status <- statuses
      articles <- Gen.choose(0, 3)
      unreviewed <- Gen.choose(0, 2)
      compileOpen <- Gen.choose(0, 2)
      seed <- Gen.option(states)
      proposal <- Gen.option(Gen.oneOf(Manager.Item.Status.values.toSeq))
      settled <- Gen.option(Gen.choose(0, 96))
    yield AutopilotPolicy.NextFacts(
      status,
      articles = Raw.count(articles),
      unreviewed = Raw.count(unreviewed),
      compileOpen = Raw.count(compileOpen),
      seed = seed,
      proposal = proposal,
      proposalSettled = settled.map(Raw.at)
    )

  def planChecks: Gen[ArticlePlanCheck] =
    for
      articles <- Gen.containerOf[Vector, ArticlePlanCheck.Article](
        for
          index <- Gen.choose(0, 9)
          slug <- Gen.oneOf(ArticlePlanCheck.Availability.values.toSeq)
          hits <- Gen.choose(0, 6)
        yield ArticlePlanCheck.Article(Raw.article(s"article-$index"), slug, Raw.count(hits))
      )
      least <- Gen.choose(-1, 5)
    yield ArticlePlanCheck(articles.take(4), Raw.count(least))

  def publishChecks: Gen[ArticlePublishCheck] =
    for
      change <- Gen.oneOf(ArticlePublishCheck.Change.values.toSeq)
      filter <- Gen.oneOf(ArticlePublishCheck.Filter.values.toSeq)
      hits <- Gen.option(Gen.choose(0, 6))
      problems <- Gen.choose(0, 2)
      cited <- Gen.choose(0, 3)
      slug <- Gen.oneOf(ArticlePlanCheck.Availability.values.toSeq)
      least <- Gen.choose(0, 5)
    yield ArticlePublishCheck(
      Raw.article("draft"),
      change,
      filter,
      hits.map(Raw.count),
      Vector.fill(problems)(Ruling.Problem("a dangling citation")),
      cited = Raw.count(cited),
      slug = slug,
      least = Raw.count(least)
    )

  object Raw extends Newtype[Int, Pure]:
    def count(value: Int): AutopilotPolicy.Count = AutopilotPolicy.Count.lift.carried(carry(value))
    def number(count: AutopilotPolicy.Count): Int = unwrap(lift.carried(count))
    def hours(value: Int): AutopilotPolicy.Hours = AutopilotPolicy.Hours.lift.carried(carry(value))
    def days(value: Int): AutopilotPolicy.Days = AutopilotPolicy.Days.lift.carried(carry(value))
    def dayCount(value: AutopilotPolicy.Days): Int = unwrap(lift.carried(value))
    def goal(slug: String): Goal.Slug = Goal.Slug.lift.carried(Texts.of(slug))
    def slug(goal: Goal.Slug): String = Texts.raw(goal)
    def article(name: String): Ruling.Slug = Ruling.Slug.lift.carried(Texts.of(name))
    def cron(text: String): Cron.Text = Cron.Text.lift.carried(Texts.of(text))
    def text(cron: Cron.Text): String = Texts.raw(cron)
    def note(note: ApprovalService.Note): String = Texts.raw(note)
    def instant(hour: Int): Instant = Instant.parse("2026-12-01T00:00:00Z").plus(Duration.ofHours(hour.toLong))
    def at(hour: Int): AutopilotPolicy.At = atInstant(instant(hour))
    def atInstant(instant: Instant): AutopilotPolicy.At = AutopilotPolicy.At.lift.carried(Instants.of(instant))
    def hour(at: AutopilotPolicy.At): Int =
      Duration.between(instant(0), Instants.raw(at)).toHours.toInt

  object Texts extends Newtype[String, Pure]:
    def of(raw: String): Texts.T = carry(raw)
    def raw[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

  object Instants extends Newtype[Instant, Pure]:
    def of(raw: Instant): Instants.T = carry(raw)
    def raw(at: AutopilotPolicy.At): Instant = unwrap(lift.carried(at))
