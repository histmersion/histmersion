package com.histmersion
package server

import api.research.workflows.ReviewAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
  JsonCheckpoint,
  Lease,
  OutputComparison,
  RunAdmission,
  RunModels,
  RunOptionsParser,
  RunPrograms,
  RunSelection,
  RunService,
  RunState,
  RunSteps,
  RunToken,
  RunTokens,
  StepAttempt,
  StepState,
  StepTokens,
  ToolName
}
import domain.automation.agents.generation.CanonicalFiles
import domain.automation.approvals.{ApprovalSettlement, DecisionPolicy, RunApprovalStore, StoredProposals}
import domain.automation.models.{
  Admissions,
  Answer,
  Budgets,
  Chain,
  JsonAnswer,
  Message,
  ModelClient,
  ModelClients,
  ModelCooldownService,
  ModelPicker,
  ModelRef,
  ModelSettings,
  ModelSettingsService,
  ModelStep,
  ModelTurn,
  PlanFloors,
  PlanPool,
  PlanPoolService,
  PlanRefresh,
  Price,
  ReservingClient,
  ReservingClients,
  Spending,
  ToolLoop,
  Usage
}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.formatting.MarkdownParser
import domain.library.search.Search
import domain.research.articles.{
  Article,
  CoverageService,
  CritiqueService,
  DraftService,
  FilterEffect,
  FormattingService,
  Slug,
  WritingService
}
import domain.research.articles.review.Ledger
import domain.research.workflows.{
  FilterInferrer,
  ResearchStorage,
  ReviewArticle,
  ReviewComparison,
  ReviewedArticles,
  ReviewFixer,
  ReviewPanel,
  ReviewPanelist,
  ReviewRecords,
  ReviewWrites
}
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

trait ReviewWorkflowContract extends FunSuite:
  import ReviewWorkflowContract.{*, given}

  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A

  test("review-article asks its panel at once, records the findings in the ledger and logs the pass"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted(rules = Vector(pass), cold = Vector(read), skeptic = Vector(minor)), Final.Never)
      val (run, result) = rig.started(Fixing.Off)
      assertEquals(result.state, RunState.Done)
      assertEquals(
        rig.names(run),
        Vector(
          "ledger",
          "snapshot-1",
          "mechanical-1",
          "rules-1",
          "cold-reader-1",
          "skeptic-1",
          "ledger-1",
          "merge-1",
          "proposals-1",
          "record"
        )
      )
      assertEquals(rig.seqs(run), Vector(1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
      assertEquals(rig.asked.get().map(_._1).sorted, Vector("cold-reader", "rules", "skeptic"))
      val ledger = value(world.ledgers.ledger(slug)).getOrElse(fail("the ledger is written"))
      assertEquals(ledger.open.map(_.finding.id), Vector(Ledger.Finding.Id("S1")))
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      assert(logged.exists(_.startsWith("review-article [[zq-tin]]: round 1 → MINOR")), logged.mkString)
    }

  test("a fix run writes the fixer's revision, re-checks the claimed finding and closes it in the ledger"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(
          rules = Vector(major),
          cold = Vector(read),
          skeptic = Vector(skepticPass),
          fixer = Vector(fixing),
          recheck = Vector(fixedRules)
        ),
        Final.Never
      )
      val (run, result) = rig.started(Fixing.On)
      assertEquals(result.state, RunState.Done)
      assertEquals(
        rig.names(run).drop(9),
        Vector("fixer-1", "patch-1", "snapshot-2", "mechanical-2", "rules-check-2", "ledger-2", "merge-2", "record")
      )
      assertEquals(
        value(world.articles.load(slug)).map(_.body.shown.contains("the scarce half of bronze")),
        Some(true)
      )
      val ledger = value(world.ledgers.ledger(slug)).getOrElse(fail("the ledger is written"))
      assertEquals(
        ledger.entries.map(entry => entry.finding.id -> entry.status),
        Vector(Ledger.Finding.Id("R1") -> Ledger.Status.Fixed)
      )
      assertEquals(rig.asked.get().count(_._1 == "fixer"), 1)
      assertEquals(rig.asked.get().count(_._1 == "recheck"), 1)
      assert(
        rig.asked.get().filter(_._1 == "fixer").forall(_._2.tools.map(_.name).contains(ToolName("check_edits"))),
        rig.asked.get().filter(_._1 == "fixer").map(_._2.tools.map(_.name)).toString
      )
    }

  test("a review manager's fix run, as research-kinds under the shipped policy, reads, patches and ledgers"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(
          rules = Vector(major),
          cold = Vector(read),
          skeptic = Vector(skepticPass),
          fixer = Vector(fixing),
          recheck = Vector(fixedRules)
        ),
        Final.Never,
        starter = Principal.System(SystemRole.ResearchKinds)
      )
      val (run, result) = rig.started(Fixing.On)
      assertEquals(run.row.starter, Some(Principal.System(SystemRole.ResearchKinds)))
      assertEquals(result.state, RunState.Done)
      assertEquals(
        value(world.articles.load(slug)).map(_.body.shown.contains("the scarce half of bronze")),
        Some(true)
      )
      val ledger = value(world.ledgers.ledger(slug)).getOrElse(fail("the ledger is written"))
      assertEquals(
        ledger.entries.map(entry => entry.finding.id -> entry.status),
        Vector(Ledger.Finding.Id("R1") -> Ledger.Status.Fixed)
      )
    }

  test("a person's edit while the fixer works keeps their text, warns, and the next pass reviews it whole"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(
          rules = Vector(major),
          cold = Vector(read),
          skeptic = Vector(skepticPass),
          fixer = Vector(fixing),
          recheck = Vector(fixedRules)
        ),
        Final.Never,
        during = new During:
          def turn(kind: String): Unit =
            if kind == "fixer" then
              val _ = value(
                world.writing.patch(slug, personsPatch, WritingService.Gate.Lenient, summon[Creator])(using
                  Granted.ResearchWrite(Principal.Local)
                )
              )
      )
      val (run, result) = rig.started(Fixing.On)
      assertEquals(result.state, RunState.Done, result.row.observed.toString)
      val body = value(world.articles.load(slug)).map(_.body.shown).getOrElse(fail("article"))
      assert(body.contains("The mines, a person wrote, are open"), body)
      assert(!body.contains("the scarce half of bronze"), body)
      assert(
        result.row.observed.warnings.exists(_.shown.contains("the article changed while the fixer worked")),
        result.row.observed.warnings.toString
      )
      assert(rig.names(run).contains("rules-2"), rig.names(run).mkString(", "))
    }

  test("a dry fix run writes nothing, yet re-checks the unwritten revision"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(
          rules = Vector(major),
          cold = Vector(read),
          skeptic = Vector(skepticPass),
          fixer = Vector(fixing),
          recheck = Vector(fixedRules)
        ),
        Final.Never
      )
      val (run, result) = rig.started(Fixing.On, RunJobs.Dry.Yes)
      assertEquals(result.state, RunState.Done)
      assertEquals(
        value(world.articles.load(slug)).map(_.body.shown.contains("the scarce half of bronze")),
        Some(false)
      )
      assertEquals(value(world.ledgers.ledger(slug)), None)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      assert(rig.names(run).contains("rules-check-2"))
      val written = value(world.storage.journal.attempts(run.row.id)).filter(_.checkpoint.name.shown == "patch-1")
      assert(written.exists(_.wouldWrite.nonEmpty))
    }

  test("compare: two review runs side by side — verdicts, findings per reviewer and kind, the majors they share"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(
          rules = Vector(major, major.replace("not defined", "not defined at all")),
          cold = Vector(read),
          skeptic = Vector(minor, skepticPass)
        ),
        Final.Never
      )
      val (first, done) = rig.started(Fixing.Off, RunJobs.Dry.Yes)
      val (second, again) = rig.started(Fixing.Off, RunJobs.Dry.Yes)
      assertEquals((done.state, again.state), (RunState.Done, RunState.Done))
      val compared = ReviewComparison(ResearchStorage.reviewArticle).compare(
        Vector(
          OutputComparison
            .Run(first.row.id, OutputComparison.Label("first"), value(world.storage.journal.attempts(first.row.id))),
          OutputComparison
            .Run(second.row.id, OutputComparison.Label("second"), value(world.storage.journal.attempts(second.row.id)))
        )
      )
      assertEquals(
        compared.rows.map(row => row.label.shown -> row.cells.map(_.shown)),
        Vector(
          "verdict (last round)" -> Vector("MAJOR", "MAJOR"),
          "rounds" -> Vector("1", "1"),
          "rules (round 1)" -> Vector("MAJOR · 1 major, 0 minor", "MAJOR · 1 major, 0 minor"),
          "cold-reader (round 1)" -> Vector("PASS · 0 major, 0 minor", "PASS · 0 major, 0 minor"),
          "skeptic (round 1)" -> Vector("MINOR · 0 major, 1 minor", "PASS · 0 major, 0 minor"),
          "mechanical (round 1)" -> Vector("0 major, 0 minor", "0 major, 0 minor"),
          "kind: date (round 1)" -> Vector("1", "0"),
          "kind: term (round 1)" -> Vector("1", "1")
        )
      )
      assertEquals(
        compared.sections.map(section => section.lines.map(_.shown)),
        Vector(
          Vector("first × second: 1 shared of 1 and 1 (R1 ↔ R1)"),
          Vector("R1 major (Intro): tin is not defined"),
          Vector("R1 major (Intro): tin is not defined at all")
        )
      )
    }

  test("#1840: on the last attempt a rules answer without verified spot-checks is kept, with a warning on the run"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(rules = Vector(pass), cold = Vector(read), skeptic = Vector(skepticPass)),
        Final.Never,
        spotChecks = ReviewPanel.Count(1)
      )
      val (run, result) = rig.started(Fixing.Off)
      assertEquals(result.state, RunState.Done)
      assertEquals(rig.asked.get().count(_._1 == "rules"), 2)
      val warnings = value(world.storage.runs.found(run.row.id)).row.observed.warnings.map(_.shown)
      assert(
        warnings.contains(
          "rules: unverified — spot-checks: 0 of the 1 required were verified on different sources"
        ),
        warnings.mkString("\n")
      )
    }

  test("--model-for: the overridden role's calls use its model, the other roles keep theirs; over --model too"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(rules = Vector(pass), cold = Vector(read), skeptic = Vector(skepticPass)),
        Final.Never,
        selecting = Selecting.Configured
      )
      val overridden = RunJobs.Document("""{"fix":false,"modelFor":[{"role":"reviewer","model":"local:haiku-sim"}]}""")
      val (first, done) = rig.startedWith(overridden, None)
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(
        rig.models(first),
        Vector(
          "rules-1" -> "local:haiku-sim",
          "cold-reader-1" -> "local:review-fixture",
          "skeptic-1" -> "local:review-fixture"
        )
      )
      val (second, again) = rig.startedWith(overridden, Some(RunJobs.Model("local:run-model")))
      assertEquals(again.state, RunState.Done)
      assertEquals(
        rig.models(second),
        Vector("rules-1" -> "local:haiku-sim", "cold-reader-1" -> "local:run-model", "skeptic-1" -> "local:run-model")
      )
    }

  test("a master review run stopped after merge-1 continues from proposals-1 with no model call"):
    withWorld { world =>
      seed(world)
      val _ = value(world.ledgers.put(masterLedger, summon[Creator])(using Granted.ResearchWrite(Principal.Local)))
      val rig = Rig(world, Scripted(), Final.Never)
      val run = rig.paused(Fixing.Off, stoppedAfterMerge)
      val result = rig.resumed(run)
      assertEquals(result.state, RunState.Done)
      assertEquals(rig.asked.get(), Vector.empty)
      assertEquals(rig.names(run).drop(8), Vector("proposals-1", "record"))
      assertEquals(rig.seqs(run), Vector(1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      assert(logged.exists(_.startsWith("review-article [[zq-tin]]: round 1 → MAJOR")), logged.mkString)
    }

  test("a master fix run paused at skeptic-check-2 asks only the skeptic's re-check and finishes the pass"):
    withWorld { world =>
      seed(world)
      val _ = value(
        world.writing.patch(slug, revisedPatch, WritingService.Gate.Lenient, summon[Creator])(using
          Granted.ResearchWrite(Principal.Local)
        )
      )
      val rig = Rig(world, Scripted(recheck = Vector(fixedSkeptic)), Final.Never)
      val run = rig.paused(Fixing.On, pausedAtSkepticCheck)
      val result = rig.resumed(run)
      assertEquals(result.state, RunState.Done)
      assertEquals(rig.asked.get().map(_._1), Vector("recheck"))
      assertEquals(
        rig.names(run).drop(13),
        Vector("rules-check-2", "skeptic-check-2", "ledger-2", "merge-2", "record")
      )
      assertEquals(rig.seqs(run).drop(13), Vector(14, 15, 16, 17, 18))
      val ledger = value(world.ledgers.ledger(slug)).getOrElse(fail("the ledger is written"))
      assertEquals(
        ledger.entries.map(entry => entry.finding.id -> entry.status),
        Vector(Ledger.Finding.Id("R1") -> Ledger.Status.Fixed, Ledger.Finding.Id("S1") -> Ledger.Status.Fixed)
      )
    }

object ReviewWorkflowContract:
  private given Creator = Creator.unrecorded
  def value[A](answer: Either[Problems, A]): A = ResearchWorkflowContract.value(answer)

  enum Fixing derives CanEqual:
    case On, Off

  enum Final derives CanEqual:
    case Never, Clear

  enum Selecting derives CanEqual:
    case Fixed, Configured

  def slug: Slug = Slug("zq-tin")

  private def text: String =
    "Tin reached the Aegean by sea [[zq2019_tin]].\n\n## Disagreements\n\nThe date of the wreck is argued [[zq2020_wreck]].\n\n" +
      "## Open questions\n\nThe mines are open [[zq2021_mines]].\n\n## Not used\n\n- [[zq2022_walls]]: about walls."

  private def revised: String = text.replace("Tin reached", "Tin, the scarce half of bronze, reached")

  def seed(world: ResearchWorkflowContract.World): Unit =
    Vector(Citekey("zq2019_tin"), Citekey("zq2020_wreck"), Citekey("zq2021_mines"), Citekey("zq2022_walls")).foreach {
      key =>
        val _ = value(
          world.sources.put(key, ApprovalEffectsContract.source, summon[Creator])(using
            Granted.LibraryWrite(Principal.Local)
          )
        )
    }
    val _ = value(
      world.writing.put(
        slug,
        Article.Put.Asked(
          title = Article.Title("Tin"),
          kind = Article.Kind.Word("concept"),
          body = Article.Body.lift.carried(Typed.of(text)),
          summary = None,
          tags = Vector.empty,
          regions = Vector.empty,
          start = None,
          end = None,
          filter = None,
          reasons = Vector.empty
        ),
        WritingService.Gate.Lenient,
        summon[Creator]
      )(using Granted.ResearchWrite(Principal.Local))
    )

  def revisedPatch: Article.Patch.Asked = Article.Patch.Asked(
    title = None,
    summary = None,
    body = Some(Article.Body.lift.carried(Typed.of(revised))),
    append = None,
    section = None,
    tags = None,
    regions = None,
    period = None,
    kind = None,
    expected = None,
    filter = None,
    reasons = Vector.empty,
    critiques = Vector.empty
  )

  trait During extends SharedCapability:
    def turn(kind: String): Unit

  object During:
    def none: During = new During:
      def turn(kind: String): Unit = ()

  def personsPatch: Article.Patch.Asked =
    revisedPatch
      .modify(_.body)
      .setTo(
        Some(
          Article.Body.lift.carried(Typed.of(text.replace("The mines are open", "The mines, a person wrote, are open")))
        )
      )

  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def json(text: String): String =
    "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

  def pass: String =
    """{"verdict":"PASS","findings":[],"filter":"none","uncitedRelevant":[],"statusesSilent":[],"spotChecks":[],"checks":[]}"""
  def major: String =
    """{"verdict":"MAJOR","findings":[{"severity":"major","kind":"term","where":"Intro","quote":"Tin reached the Aegean by sea",""" +
      """"problem":"tin is not defined","fix":"define it","evidence":[],"pair":null}],"filter":"none","uncitedRelevant":[],""" +
      """"statusesSilent":[],"spotChecks":[],"checks":[]}"""
  def read: String =
    """{"verdict":"PASS","explainBack":"It asks how tin reached the Aegean.","emptySlots":[],"findings":[],""" +
      """"termsUndefined":0,"opaqueSentences":0,"lostAt":null,"checks":[]}"""
  def minor: String =
    """{"verdict":"MINOR","findings":[{"severity":"minor","kind":"date","where":"Open questions","quote":"",""" +
      """"problem":"a source is missing","fix":"fix it","evidence":[],"pair":null}],"proposals":[],"claimsChecked":4,""" +
      """"checks":[],"notMaterial":[]}"""
  def skepticPass: String =
    """{"verdict":"PASS","findings":[],"proposals":[],"claimsChecked":4,"checks":[],"notMaterial":[]}"""
  def fixing: String =
    """{"edits":[{"op":"replace","anchor":"Tin reached the Aegean by sea","text":"Tin, the scarce half of bronze, reached the Aegean by sea"}],""" +
      """"applied":["R1"],"rejected":[],"unresolvedMoved":[],"notes":"","reasons":[],"wontFix":[],"setAside":[]}"""
  def fixedRules: String =
    """{"checks":[{"id":"R1","fixed":true,"quote":"Tin, the scarce half of bronze","note":"defined"}],"findings":[],"lessons":[]}"""
  def fixedSkeptic: String =
    """{"checks":[{"id":"S1","fixed":true,"quote":"The date of the wreck is argued","note":"now argued with its sources"}],""" +
      """"findings":[],"lessons":[]}"""

  private def finding(id: String, reviewer: String, kind: String, quote: String, problem: String): String =
    s"""{"escalated":false,"evidence":[],"fix":"fix it","id":"$id","kind":"$kind","pair":null,"problem":"$problem",""" +
      s""""quote":"$quote","reviewer":"$reviewer","severity":"major","where":"Intro"}"""

  private def rulesMajor: String = finding(
    id = "R1",
    reviewer = "rules",
    kind = "term",
    quote = "Tin reached the Aegean by sea",
    problem = "tin is not defined"
  )
  private def skepticMajor: String = finding(
    id = "S1",
    reviewer = "skeptic",
    kind = "date",
    quote = "The date of the wreck is argued",
    problem = "the date has no support in the record"
  )

  private def entry(found: String): String =
    s"""{"claimed":false,"closed":null,"deferred":null,"finding":$found,"notFixed":null,"notFixedCount":0,""" +
      """"reopened":0,"round":1,"run":"6a1f0c2e-0000-4000-8000-0000000000aa","status":"open"}"""

  private def emptyLedger: String = """{"entries":[],"lessons":[],"slug":"zq-tin","task":null}"""
  private def openLedger: String =
    s"""{"entries":[${entry(rulesMajor)},${entry(skepticMajor)}],"lessons":[],"slug":"zq-tin","task":null}"""

  def masterLedger: Ledger =
    ResearchStorage.reviewArticle.ledger
      .read(Checkpoint.Output.lift.carried(Typed.of(emptyLedger)))
      .fold(why => throw AssertionError(why.shown), identity)

  private def snapshot(body: String): String =
    s"""{"body":${json(body)},"cited":[],"coverage":null,"critiques":[],"kind":"concept","slug":"zq-tin",""" +
      """"title":"Tin","truncated":false,"updatedAt":"2026-10-24T22:23:06.829499Z"}"""

  private def report(reviewer: String, verdict: String, findings: String, explain: String): String =
    s"""{"checks":[],"emptySlots":[],"explainBack":$explain,"findings":[$findings],"notMaterial":[],"proposals":[],""" +
      s""""reviewer":"$reviewer","spotChecks":[],"verdict":"$verdict"}"""

  private def merged: String =
    s"""{"deferred":[],"emptySlots":[],"explainBack":"It asks how tin reached the Aegean.",""" +
      s""""findings":[$rulesMajor,$skepticMajor],"proposals":[],"round":1,"verdict":"MAJOR"}"""

  private def fixer: String =
    s"""{"applied":["R1","S1"],"body":${json(
        revised
      )},"edits":[{"anchor":"Tin reached the Aegean by sea","index":1,""" +
      """"op":"replace","problem":null,"text":"Tin, the scarce half of bronze, reached the Aegean by sea"}],"notFixed":[],""" +
      """"notes":"","pairsAside":[],"reasons":[],"rejected":[],"repaired":[],"repairs":[],"setAside":[],""" +
      """"unresolvedMoved":[],"unverified":[],"wontFix":[],"wordsAfter":40,"wordsBefore":35}"""

  private def rulesCheck: String =
    """{"checks":[{"fixed":true,"id":"R1","note":"checked","quote":"Tin, the scarce half of bronze"}],"findings":[],""" +
      """"lessons":[],"reviewer":"rules"}"""

  final case class Seeded(name: Checkpoint.Name, document: Checkpoint.Output)

  private def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(Typed.of(document))

  def stoppedAfterMerge: Vector[Seeded] = Vector(
    Seeded(Checkpoint.Name("ledger"), output(emptyLedger)),
    Seeded(Checkpoint.Name("snapshot-1"), output(snapshot(text))),
    Seeded(Checkpoint.Name("mechanical-1"), output("[]")),
    Seeded(
      Checkpoint.Name("rules-1"),
      output(report(reviewer = "rules", verdict = "MAJOR", findings = rulesMajor, explain = "null"))
    ),
    Seeded(
      Checkpoint.Name("cold-reader-1"),
      output(
        report(
          reviewer = "cold-reader",
          verdict = "PASS",
          findings = "",
          explain = "\"It asks how tin reached the Aegean.\""
        )
      )
    ),
    Seeded(
      Checkpoint.Name("skeptic-1"),
      output(report(reviewer = "skeptic", verdict = "MAJOR", findings = skepticMajor, explain = "null"))
    ),
    Seeded(Checkpoint.Name("ledger-1"), output(openLedger)),
    Seeded(Checkpoint.Name("merge-1"), output(merged))
  )

  def pausedAtSkepticCheck: Vector[Seeded] = stoppedAfterMerge ++ Vector(
    Seeded(Checkpoint.Name("proposals-1"), output("[]")),
    Seeded(Checkpoint.Name("fixer-1"), output(fixer)),
    Seeded(Checkpoint.Name("patch-1"), output("""{"written":true,"conflict":false,"previousVersion":1}""")),
    Seeded(Checkpoint.Name("snapshot-2"), output(snapshot(revised))),
    Seeded(Checkpoint.Name("mechanical-2"), output("[]")),
    Seeded(Checkpoint.Name("rules-check-2"), output(rulesCheck))
  )

  final case class Scripted(
      rules: Vector[String] = Vector.empty,
      cold: Vector[String] = Vector.empty,
      skeptic: Vector[String] = Vector.empty,
      fixer: Vector[String] = Vector.empty,
      recheck: Vector[String] = Vector.empty
  )

  final class Rig(
      world: ResearchWorkflowContract.World,
      scripted: Scripted,
      last: Final,
      spotChecks: ReviewPanel.Count = ReviewPanel.Count(0),
      selecting: Selecting = Selecting.Fixed,
      during: During = During.none,
      starter: Principal = Principal.Local
  ) extends SharedCapability:
    val asked: SharedState[Vector[(String, ModelTurn.Request)]] = SharedState(Vector.empty)
    private val authorizer = ShippedPolicy.authorizer
    private val proposals = StoredProposals()
    private val settlement = ApprovalSettlement(
      proposals,
      Vector(FilterEffect(proposals, world.articles, world.writing, authorizer)),
      ResearchAnswers()
    )
    private val settings = Live.fixed(
      ReviewArticle.Settings(
        maxRounds = ReviewPanel.Count(2),
        roundsCap = ReviewPanel.Count(5),
        articleChars = ReviewPanel.Count(60000),
        fixerMaxTokens = ToolLoop.MaxTokens(4096),
        fixerTurnsPerFinding = ReviewPanel.Count(1),
        fixerTurnsCap = ReviewPanel.Count(8),
        recheckTurns = ReviewPanel.Count(3),
        spotChecks = spotChecks,
        ledgerClosedLines = ReviewPanel.Count(60),
        finalPanel = last match
          case Final.Never => ReviewArticle.FinalPanel.Never
          case Final.Clear => ReviewArticle.FinalPanel.Clear,
        critiquePairs = ReviewPanel.Count(40),
        critiqueReasoned = ReviewPanel.Count(40),
        minRatio = ReviewPanel.MinRatio(0.9),
        reasonChars = ReviewPanel.Count(500),
        backlogChars = Ledger.Backlog.Chars(1500),
        steps = ModelStep
          .Limits(
            ToolLoop.Iteration(3),
            ToolLoop.MaxTokens(1024),
            ModelStep.Retries(1),
            ModelStep.Chars(60000),
            ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
          ),
        limit = Duration.ofSeconds(30)
      )
    )
    private val policy = Live.fixed(
      DecisionPolicy(automatic = Set.empty, held = Set.empty, authority = Set.empty, autoWait = None)
    )
    private val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("review-fixture"))
    private val shapes: Vector[(String, Answer.Shape)] = Vector(
      "rules" -> ReviewPanelist.shape[ReviewAnswer.Rules],
      "cold-reader" -> ReviewPanelist.shape[ReviewAnswer.ColdReader],
      "skeptic" -> ReviewPanelist.shape[ReviewAnswer.Skeptic],
      "recheck" -> ReviewPanelist.shape[ReviewAnswer.Recheck],
      "fixer" -> ReviewPanelist.shape[ReviewAnswer.Fixer]
    )
    private def script(kind: String): Vector[String] = kind match
      case "rules"       => scripted.rules
      case "cold-reader" => scripted.cold
      case "skeptic"     => scripted.skeptic
      case "recheck"     => scripted.recheck
      case _             => scripted.fixer
    private val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val kind = shapes.find(_._2 == request.answer).fold("unknown")(_._1)
          during.turn(kind)
          val seen = asked.updateAndGet(_ :+ (kind -> request)).count(_._1 == kind)
          val answers = script(kind)
          Right(
            ModelTurn(
              Some(
                Message.Text.lift.carried(Typed.of(answers.lift(seen - 1).orElse(answers.lastOption).getOrElse("{}")))
              ),
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              None,
              ModelTurn.ServedBy("fixture-served")
            )
          ))
      def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
      def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector(ref))
      def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
        Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
    private val codecs = ResearchStorage.reviewArticle
    private val records = ReviewRecords(world.sources, authorizer)
    private val formatting = FormattingService(
      FormattingService.Site(world.articles, world.sources, MarkdownParser.tables, world.clock)
    )
    private val drafts = DraftService(DraftService.Site(world.articles, world.sources, formatting))
    private val critiques = CritiqueService(CritiqueService.Site(world.articles, world.sources, world.citations))
    private val spending = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(
        Spending(
          Budgets(
            Budgets.Usd.lift.carried(Dollars.ten),
            Budgets.Usd.lift.carried(Dollars.ten),
            Budgets.PerRun(Budgets.Usd.lift.carried(Price.Usd.none), Usage.Tokens.none),
            ReservingClient.Weight.lift.carried(Price.Usd.none),
            Usage.Tokens.none
          ),
          Vector.empty,
          Vector.empty,
          value(Price.Spec.prices(Price.Spec("review-fixture=0/0;haiku-sim=0/0;run-model=0/0"))),
          PlanPool.Logins.plans
        )
      )
    private val selection: FilterInferrer.Selection = selecting match
      case Selecting.Fixed =>
        new FilterInferrer.Selection:
          def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, ModelRef] = Right(ref)
      case Selecting.Configured =>
        val memory = SharedMemory()
        val saved = ModelSettingsService.InMemory(memory.cell(ModelSettings.none))
        val defaults = ModelSettings.Defaults(
          chains =
            AgentRole.values.toVector.map(role => role -> Chain.Spec.chain(Chain.Spec("local:review-fixture"))).toMap,
          fallthrough = Set.empty,
          allowances = Right(Vector.empty),
          prices = Price.Spec.prices(Price.Spec("review-fixture=0/0;haiku-sim=0/0;run-model=0/0"))
        )
        val floors = value(PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")))
        val refresh = PlanRefresh(
          PlanPoolService.InMemory(memory.cell(PlanPoolService.Pools.none)),
          PlanRefresh.Reader.none,
          Live.fixed(
            PlanRefresh.Settings(
              claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
              chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
              default = PlanFloors.Floor(10),
              margin = PlanFloors.Floor(10),
              gap = PlanRefresh.Seconds(600L),
              poll = PlanRefresh.Seconds(60L),
              cooldown = PlanRefresh.Seconds(3_600L)
            )
          ),
          world.clock
        )
        FilterInferrer.Selection(
          RunSelection(
            saved,
            Live.fixed(defaults),
            ModelPicker(
              clients,
              spending,
              Admissions.of(Vector.empty, Vector.empty),
              refresh,
              ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)),
              world.clock
            ),
            RunOptionsParser
          )
        )
    private val canonical =
      value(CanonicalFiles.bundledSource(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector))
    private val program = ReviewArticle(
      ReviewedArticles(
        settings,
        RunOptionsParser,
        ReviewedArticles.Site(
          world.articles,
          world.sources,
          world.ledgers,
          CoverageService(
            CoverageService
              .Site(world.articles, world.sources, world.search, world.citations, Search.Selection.Most(1000))
          ),
          critiques,
          drafts,
          formatting,
          world.queues,
          authorizer
        ),
        ReviewWrites(
          world.articles,
          world.writing,
          world.ledgers,
          world.approvals,
          proposals,
          settlement,
          policy,
          codecs,
          authorizer
        ),
        world.clock
      ),
      ReviewPanelist(
        canonical,
        ReviewPanelist.Answers(
          rules = JsonAnswer.of[ReviewAnswer.Rules](ReviewPanelist.shape[ReviewAnswer.Rules]),
          rulesRaw = JsonCheckpoint.of[ReviewAnswer.Rules],
          coldReader = JsonAnswer.of[ReviewAnswer.ColdReader](ReviewPanelist.shape[ReviewAnswer.ColdReader]),
          coldReaderRaw = JsonCheckpoint.of[ReviewAnswer.ColdReader],
          skeptic = JsonAnswer.of[ReviewAnswer.Skeptic](ReviewPanelist.shape[ReviewAnswer.Skeptic]),
          skepticRaw = JsonCheckpoint.of[ReviewAnswer.Skeptic],
          recheck = JsonAnswer.of[ReviewAnswer.Recheck](ReviewPanelist.shape[ReviewAnswer.Recheck]),
          recheckRaw = JsonCheckpoint.of[ReviewAnswer.Recheck]
        ),
        codecs,
        settings,
        selection,
        records
      ),
      ReviewFixer(
        canonical,
        JsonAnswer.of[ReviewAnswer.Fixer](ReviewPanelist.shape[ReviewAnswer.Fixer]),
        JsonCheckpoint.of[ReviewAnswer.Fixer],
        codecs,
        settings,
        selection,
        records,
        ReviewFixer.Site(world.articles, drafts, critiques, authorizer)
      ),
      codecs
    )
    private val composition =
      TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    private val registry: AgentRegistry^ = composition.agentRegistryWith(None)
    private val programs = RunPrograms(
      Vector(program),
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] =
          Right(record.row.starter.getOrElse(Principal.Local))
      ,
      registry.contributions,
      authorizer,
      StepTokens(
        RunTokens(world.clock, Random(79L), SharedState(Vector.empty)),
        authorizer,
        RunToken.Grace.of(Duration.ofSeconds(60))
      ),
      new RunPrograms.Clients:
        def forRun(record: RunService.Record): Either[Problems, ModelClients] = Right(clients)
      ,
      spending,
      new RunModels.Whole:
        def request(
            definition: AgentDefinition.Name,
            known: Vector[ToolName],
            offered: Vector[ToolName],
            token: Secret[RunToken.Text]
        ): ModelStep = ModelStep(None, known, Vector.empty, None, None)
      ,
      limits = Live.fixed(settings.current.steps),
      admission = RunAdmission.open,
      selection = RunSelection.single,
      options = Some(RunOptionsParser)
    )
    val engine: Engine = Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      programs,
      world.clock,
      SharedMemory(),
      RunErrors(ResearchAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording()),
      RunSupervisorFixture.watchdog,
      approvals = Some(RunApprovalStore(world.approvals))
    )
    val lease: Lease =
      value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("review:1"), Lease.Ttl(300L)))

    private def queued(fixing: Fixing, dry: RunJobs.Dry): RunService.Record =
      value(
        engine.start(
          lease,
          RunService.Request(
            RunJobs.Pipeline("review-article"),
            RunJobs.Target.lift.carried(slug),
            fixing match
              case Fixing.On  => RunJobs.Document("""{"fix":true,"rounds":2}""")
              case Fixing.Off => RunJobs.Document("""{"fix":false}"""),
            dry,
            starter = Some(starter),
            specification = RunJobs.Specification.empty
          )
        )
      )

    def started(fixing: Fixing, dry: RunJobs.Dry = RunJobs.Dry.No): (RunService.Record, RunService.Record) =
      val run = queued(fixing, dry)
      (run, value(engine.execute(lease, run.row.id)))

    def paused(fixing: Fixing, seeded: Vector[Seeded]): RunService.Record =
      val run = queued(fixing, RunJobs.Dry.No)
      val running =
        value(world.storage.runs.transition(lease, run.row.id, expected = RunState.Queued, to = RunState.Running))
      seeded.zipWithIndex.foreach { (step, index) =>
        val _ = value(
          world.storage.journal.record(
            lease,
            StepAttempt(
              run = running.row.id,
              checkpoint = Checkpoint(
                Checkpoint.Seq.lift.carried(Count.of(index + 1)),
                step.name,
                StepState.Done,
                step.document
              ),
              attempt = StepState.Attempt(1),
              kind = StepAttempt.Kind.Code,
              model = None,
              actualModel = None,
              usage = Usage.none,
              cost = Price.Usd.none,
              error = None,
              started = RunJobs.Stamp.now(world.clock),
              finished = RunJobs.Stamp.now(world.clock),
              wouldWrite = None,
              firstCallTokens = None,
              turns = None,
              trace = Vector.empty
            )
          )
        )
      }
      val _ = value(world.storage.runs.transition(lease, run.row.id, expected = RunState.Running, to = RunState.Paused))
      value(world.storage.runs.transition(lease, run.row.id, expected = RunState.Paused, to = RunState.Queued))

    def resumed(run: RunService.Record): RunService.Record = value(engine.execute(lease, run.row.id))

    def startedWith(params: RunJobs.Document, model: Option[RunJobs.Model]): (RunService.Record, RunService.Record) =
      val run = value(
        engine.start(
          lease,
          RunService.Request(
            RunJobs.Pipeline("review-article"),
            RunJobs.Target.lift.carried(slug),
            params,
            RunJobs.Dry.Yes,
            starter = Some(Principal.Local),
            specification = RunJobs.Specification.empty.modify(_.model).setTo(model)
          )
        )
      )
      (run, value(engine.execute(lease, run.row.id)))

    def models(run: RunService.Record): Vector[(String, String)] =
      done(run).flatMap(attempt => attempt.model.map(model => attempt.checkpoint.name.shown -> model.shown))

    def names(run: RunService.Record): Vector[String] =
      done(run).map(_.checkpoint.name.shown)

    def seqs(run: RunService.Record): Vector[Int] =
      done(run).map(attempt => Count.number(attempt.checkpoint.seq))

    private def done(run: RunService.Record): Vector[StepAttempt] =
      value(world.storage.journal.attempts(run.row.id))
        .filter(_.checkpoint.state == StepState.Done)
        .sortBy(attempt => Count.number(attempt.checkpoint.seq))

  private object Dollars extends Newtype[BigDecimal, Pure]:
    def ten: T = carry(BigDecimal(10))

  private object Count extends Newtype[Int, Pure]:
    def of(number: Int): T = carry(number)
    def number(seq: Checkpoint.Seq): Int = unwrap(lift.carried(seq))
