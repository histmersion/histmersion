package com.histmersion
package domain.automation.goals

import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Span}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

import scala.util.Random

final class GoalsFileSuite extends FunSuite:
  private val at = Bundle.Time.now(Clock.fixed(Instant.parse("2026-10-05T15:00:00Z"), ZoneOffset.UTC))
  private val later = Bundle.Time.now(Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC))

  private def uid(n: Long): Id[Record] = Id.of[Record](UUID(0L, n))

  private def goal(
      n: Long,
      slug: Goal.Slug,
      title: Goal.Title,
      status: Goal.Status,
      parent: Option[Long] = None,
      notes: Option[StoredGoal.Notes] = None,
      tags: Vector[StoredGoal.Tag] = Vector.empty,
      period: Option[Span] = None,
      links: Vector[StoredGoal.Link] = Vector.empty
  ): StoredGoal = StoredGoal(
    Goal(slug, title, status),
    Carried.Mark(uid(n), Id.of[Origin](UUID(1L, 1L)), at, Creator.unrecorded),
    at,
    notes,
    tags,
    Vector.empty,
    period,
    parent.map(uid),
    None,
    None,
    None,
    links,
    Vector.empty
  )

  private def link(kind: Goal.Link.Kind, ref: Subject, note: Option[StoredGoal.Notes] = None): StoredGoal.Link =
    StoredGoal.Link(kind, ref, note, at)

  private def item(id: QueueItem.Id, text: QueueItem.Text, status: QueueItem.Status): QueueItem = QueueItem(
    id,
    Carried.Mark(uid(1000L), Id.of[Origin](UUID(1L, 1L)), at, Creator.unrecorded),
    QueueItem.List.Acquire,
    text,
    None,
    status,
    None,
    at,
    None,
    None,
    None,
    createdJob = None,
    closedJob = None
  )

  private val collapse = Span.from(start = Some(Year(-1300)), end = Some(Year(-1050))).toOption

  private val goals: Vector[StoredGoal] = Vector(
    goal(
      1,
      Goal.Slug("bronze-age"),
      Goal.Title("The Bronze Age and earlier; the Late Bronze Age collapse"),
      Goal.Status.Compiled,
      notes = Some(
        StoredGoal.Notes(
          "The Bronze Age and the periods before it; the Late Bronze Age collapse — causes, sequence, debates."
        )
      ),
      tags = Vector(StoredGoal.Tag("bronze_age"), StoredGoal.Tag("bronze_age_collapse"))
    ),
    goal(
      2,
      Goal.Slug("bronze-age-collapse"),
      Goal.Title("The Late Bronze Age collapse"),
      Goal.Status.Compiled,
      parent = Some(1),
      notes = Some(StoredGoal.Notes("Climate-primary vs stressor debate, resilience critiques.")),
      period = collapse,
      links = Vector(
        link(Goal.Link.Kind.QueueItem, Subject("522")),
        link(Goal.Link.Kind.Article, Subject("sea_peoples")),
        link(Goal.Link.Kind.QueueItem, Subject("495")),
        link(Goal.Link.Kind.Article, Subject("bronze_age_collapse")),
        link(Goal.Link.Kind.QueueItem, Subject("9999")),
        link(Goal.Link.Kind.Source, Subject("cline2014_year"), Some(StoredGoal.Notes("the anchor narrative"))),
        link(Goal.Link.Kind.Query, Subject("late bronze age collapse drought"))
      )
    ),
    goal(
      3,
      Goal.Slug("homeric-historicity"),
      Goal.Title("Homeric historicity: Troy, Ahhiyawa and oral tradition"),
      Goal.Status.Compiled,
      parent = Some(1),
      links = Vector(link(Goal.Link.Kind.Article, Subject("ahhiyawa")))
    ),
    goal(4, Goal.Slug("comparative-religion"), Goal.Title("Comparative religion and folklore"), Goal.Status.Compiled),
    goal(
      5,
      Goal.Slug("egyptian-religion"),
      Goal.Title("Egyptian religion"),
      Goal.Status.Reviewed,
      parent = Some(4),
      links = Vector(link(Goal.Link.Kind.QueueItem, Subject("601")))
    ),
    goal(
      6,
      Goal.Slug("mystery-cults"),
      Goal.Title("Mystery cults and the ergot hypothesis"),
      Goal.Status.Reviewed,
      parent = Some(4)
    )
      .modify(_.plan)
      .setTo(
        Some(
          OpenWork.Plan(
            goal = Subject("mystery-cults"),
            rationale = OpenWork.Text("Eleusis first, then the ergot debate."),
            subGoals = Vector(OpenWork.SubGoal(Subject("eleusis"), OpenWork.Text("Eleusis"), None, Vector.empty)),
            queries = Vector(OpenWork.Text("kykeon ergot")),
            works = Vector.empty,
            dropped = Vector.empty
          )
        )
      ),
    goal(7, Goal.Slug("eleusis"), Goal.Title("Eleusis"), Goal.Status.Planned, parent = Some(6)),
    goal(8, Goal.Slug("historiography"), Goal.Title("Historiography of the field"), Goal.Status.Seeding)
  )

  private val items: Vector[QueueItem] = Vector(
    item(
      QueueItem.Id(495),
      QueueItem.Text("Ingest 10.1007/s10963-021-09163-7 (hybrid OA) — Meyer & Knapp 2021"),
      QueueItem.Status.Done
    ),
    item(
      QueueItem.Id(522),
      QueueItem.Text("Dafna Langgut, Climate and Environment in the Southern Levant, 1300–300 BCE"),
      QueueItem.Status.Open
    ),
    item(
      QueueItem.Id(601),
      QueueItem.Text("Acquire Assmann, The Search for God in Ancient Egypt"),
      QueueItem.Status.Done
    )
  )

  private val titles: GoalsFile.Titles = new GoalsFile.Titles:
    private val known = Map(
      Subject("sea_peoples") -> GoalsFile.Title("The Sea Peoples"),
      Subject("bronze_age_collapse") -> GoalsFile.Title("Late Bronze Age Collapse (~1200 BCE)"),
      Subject("ahhiyawa") -> GoalsFile.Title("Ahhiyawa"),
      Subject("cline2014_year") -> GoalsFile.Title("1177 B.C.: The Year Civilization Collapsed")
    )
    def titles(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, GoalsFile.Title]] =
      Right(known.filter((ref, _) => refs(ref)))

  private object Fixture extends Newtype[String, Pure]:
    def file(text: GoalsFile.Text): String = unwrap(lift.carried(text))
    def slug(raw: String): Goal.Slug = Goal.Slug.lift.carried(carry(raw))
    def title(raw: String): Goal.Title = Goal.Title.lift.carried(carry(raw))

  private object Money extends Newtype[BigDecimal, Pure]:
    def budget(raw: BigDecimal): StoredGoal.Budget = StoredGoal.Budget.lift.carried(carry(raw))

  private def rendered(state: GoalService.State, queue: Vector[QueueItem] = items): String =
    GoalsFile.titled(state, titles) match
      case Right(titled)  => Fixture.file(GoalsFile.of(state, queue, titled).text)
      case Left(problems) => fail(s"titles refused: ${problems.toString}")

  private val expected =
    """# 🎯 GOALS — research goals
      |
      |_Generated by `histmersion export` / `histmersion queue export` from the Histmersion database. Do not edit: the next export overwrites this file. The source of truth is Histmersion (`histmersion goals …`)._
      |
      |8 goal(s): 3 top-level, 5 sub-goal(s) · planned 1 · seeding 1 · compiled 4 · reviewed 2
      |
      |---
      |
      |## The Bronze Age and earlier; the Late Bronze Age collapse
      |
      |`bronze-age` · compiled<BR>
      |**Tags:** bronze_age, bronze_age_collapse
      |
      |The Bronze Age and the periods before it; the Late Bronze Age collapse — causes, sequence, debates.
      |
      |### The Late Bronze Age collapse
      |
      |`bronze-age-collapse` · compiled<BR>
      |**Period:** 1300 BCE–1050 BCE
      |
      |Climate-primary vs stressor debate, resilience critiques.
      |
      |**Articles**
      |- [[bronze_age_collapse]] — Late Bronze Age Collapse (~1200 BCE)
      |- [[sea_peoples]] — The Sea Peoples
      |
      |**Sources**
      |- [[cline2014_year]] — 1177 B.C.: The Year Civilization Collapsed · the anchor narrative
      |
      |**Searches**
      |- "late bronze age collapse drought"
      |
      |**Queue items**
      |- [x] `#495` Ingest 10.1007/s10963-021-09163-7 (hybrid OA) — Meyer & Knapp 2021
      |- [ ] `#522` Dafna Langgut, Climate and Environment in the Southern Levant, 1300–300 BCE
      |- `#9999` (not found)
      |
      |### Homeric historicity: Troy, Ahhiyawa and oral tradition
      |
      |`homeric-historicity` · compiled
      |
      |**Articles**
      |- [[ahhiyawa]] — Ahhiyawa
      |
      |## Comparative religion and folklore
      |
      |`comparative-religion` · compiled
      |
      |### Egyptian religion
      |
      |`egyptian-religion` · reviewed
      |
      |**Queue items**
      |- [x] `#601` Acquire Assmann, The Search for God in Ancient Egypt
      |
      |### Mystery cults and the ergot hypothesis
      |
      |`mystery-cults` · reviewed
      |
      |**Approved plan**
      |
      |Eleusis first, then the ergot debate.
      |
      |- sub-goal `eleusis` — Eleusis
      |- query: kykeon ergot
      |
      |#### Eleusis
      |
      |`eleusis` · planned
      |
      |## Historiography of the field
      |
      |`historiography` · seeding
      |""".stripMargin.replace("<BR>", "  ")

  test("the whole file: header, summary, the tree nested by heading depth, titled links and the approved plan"):
    assertNoDiff(rendered(GoalService.State(goals, Vector.empty)), expected)
    assertEquals(rendered(GoalService.State(goals, Vector.empty)), expected)

  test("no goals renders the header, a zero summary and the placeholder"):
    val out = rendered(GoalService.State.empty)
    assert(out.startsWith("# 🎯 GOALS — research goals\n\n_Generated by"), out)
    assert(out.contains("0 goal(s): 0 top-level, 0 sub-goal(s)\n"), out)
    assert(out.endsWith("---\n\n_No goals._\n"), out)

  test("the order goals and links arrive in does not change the file"):
    val shuffled = Random(906).shuffle(goals).map(goal => goal.modify(_.links).using(_.reverse))
    assertEquals(rendered(GoalService.State(shuffled, Vector.empty)), expected)

  test("a goal's updated time is left out"):
    val ticked = goals.map(_.modify(_.mark.updated).setTo(later))
    assertEquals(rendered(GoalService.State(ticked, Vector.empty)), expected)

  test("a queue item's state comes from its list, and one that no longer exists keeps its id"):
    val queue = items
      .filterNot(_.id == QueueItem.Id(495))
      .map(item => if item.id == QueueItem.Id(522) then item.modify(_.status).setTo(QueueItem.Status.Done) else item)
    val out = rendered(GoalService.State(goals, Vector.empty), queue)
    assert(out.contains("- [x] `#522` Dafna Langgut"), out)
    assert(out.contains("- `#495` (not found)"), out)

  test("a queue reference that only reads as the item's number names no item"):
    val padded = Vector(
      goal(1, Goal.Slug("g"), Goal.Title("G"), Goal.Status.Planned)
        .modify(_.links)
        .setTo(
          Vector(link(Goal.Link.Kind.QueueItem, Subject("0495")))
        )
    )
    assert(rendered(GoalService.State(padded, Vector.empty)).contains("- `#0495` (not found)"))

  test("an article or source whose target is gone is marked, not dropped"):
    val gone = Vector(
      goal(
        1,
        Goal.Slug("g"),
        Goal.Title("G"),
        Goal.Status.Planned,
        links = Vector(
          link(Goal.Link.Kind.Article, Subject("deleted_article")),
          link(Goal.Link.Kind.Source, Subject("gone2020"), Some(StoredGoal.Notes("why")))
        )
      )
    )
    val out = rendered(GoalService.State(gone, Vector.empty))
    assert(out.contains("- [[deleted_article]] — (not found)"), out)
    assert(out.contains("- [[gone2020]] — (not found) · why"), out)

  test("multi-line text stays on its list line"):
    val one = Vector(
      goal(1, Goal.Slug("g"), Goal.Title("G"), Goal.Status.Planned)
        .modify(_.links)
        .setTo(
          Vector(link(Goal.Link.Kind.QueueItem, Subject("1")))
        )
    )
    val queue = Vector(item(QueueItem.Id(1), QueueItem.Text("first line\n  continued"), QueueItem.Status.Open))
    assert(rendered(GoalService.State(one, Vector.empty), queue).contains("- [ ] `#1` first line continued"))

  test("goals in a parent cycle are shown at the top level with their parent named"):
    val cycle = Vector(
      goal(1, Goal.Slug("a"), Goal.Title("A"), Goal.Status.Planned, parent = Some(2)),
      goal(2, Goal.Slug("b"), Goal.Title("B"), Goal.Status.Planned, parent = Some(1)),
      goal(3, Goal.Slug("c"), Goal.Title("C"), Goal.Status.Planned)
    )
    val out = rendered(GoalService.State(cycle, Vector.empty))
    assert(out.contains("3 goal(s): 1 top-level, 2 sub-goal(s) · planned 3"), out)
    assert(out.contains("## A\n\n`a` · planned  \n**Parent:** `b`\n"), out)
    assert(out.contains("## B\n\n`b` · planned  \n**Parent:** `a`\n"), out)
    assert(out.contains("## C\n\n`c` · planned\n"), out)

  test("headings stop at ######"):
    val chain = (0 to 6).toVector.map(n =>
      goal(
        n.toLong + 1,
        Fixture.slug(s"g$n"),
        Fixture.title(s"G$n"),
        Goal.Status.Planned,
        parent = Option.when(n > 0)(n.toLong)
      )
    )
    val out = rendered(GoalService.State(chain, Vector.empty))
    assert(out.contains("\n###### G4\n") && out.contains("\n###### G6\n") && !out.contains("#######"), out)

  test("the run cap and an open period are facts of the goal"):
    val capped = Vector(
      goal(
        1,
        Goal.Slug("g"),
        Goal.Title("G"),
        Goal.Status.Planned,
        period = Span.from(start = Some(Year(1200)), end = None).toOption
      )
        .modify(_.budgetUsd)
        .setTo(Some(Money.budget(BigDecimal("0.5"))))
    )
    val out = rendered(GoalService.State(capped, Vector.empty))
    assert(out.contains("`g` · planned  \n**Period:** from 1200 CE  \n**Run cap:** 0.5000 USD\n"), out)

  test("a plan's works say where each one is, and an empty plan without a rationale is not shown"):
    val work = OpenWork.Work(
      doi = Subject("10.1/x"),
      title = None,
      year = Some(OpenWork.Number(2001)),
      authors = Vector.empty,
      citekey = Some(Subject("smith2001_x")),
      inCorpus = OpenWork.Flag(literal = true),
      isOa = OpenWork.Flag(literal = false),
      why = OpenWork.Text("")
    )
    def plan(goal: Subject, rationale: OpenWork.Text, works: Vector[OpenWork.Work]): OpenWork.Plan =
      OpenWork.Plan(
        goal = goal,
        rationale = rationale,
        subGoals = Vector.empty,
        queries = Vector.empty,
        works = works,
        dropped = Vector.empty
      )
    val planned = plan(Subject("g"), OpenWork.Text(""), Vector(work))
    val empty = plan(Subject("h"), OpenWork.Text("  "), Vector.empty)
    val out = rendered(
      GoalService.State(
        Vector(
          goal(1, Goal.Slug("g"), Goal.Title("G"), Goal.Status.Planned).modify(_.plan).setTo(Some(planned)),
          goal(2, Goal.Slug("h"), Goal.Title("H"), Goal.Status.Planned).modify(_.plan).setTo(Some(empty))
        ),
        Vector.empty
      )
    )
    assert(out.contains("**Approved plan**\n\n- 10.1/x (2001) doi:10.1/x — in the corpus as [[smith2001_x]]\n"), out)
    assertEquals(out.split("Approved plan", -1).length, 2, out)
