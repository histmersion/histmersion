package com.histmersion
package server

import api.research.workflows.CompileAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  ApprovalCheckpoint,
  Checkpoint,
  Engine,
  JsonCheckpoint,
  Lease,
  RunAdmission,
  RunControllers,
  RunModels,
  RunOptions,
  RunOptionsParser,
  RunProgram,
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
import domain.automation.approvals.{
  ApprovalService,
  ApprovalSettlement,
  DecisionState,
  RunApprovalStore,
  StoredProposals
}
import domain.automation.goals.GoalRecordService
import domain.automation.models.{
  Answer,
  Budgets,
  JsonAnswer,
  Message,
  ModelClient,
  ModelClients,
  ModelRef,
  ModelStep,
  ModelTurn,
  PlanPool,
  Price,
  ReservingClient,
  ReservingClients,
  Spending,
  ToolLoop,
  Usage
}
import domain.automation.subjects.{Approval, Goal, Proposal, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.formatting.MarkdownParser
import domain.library.sources.{Put, Source}
import domain.research.articles.{Article, DraftService, FilterEffect, FormattingService, Slug, WritingService}
import domain.research.workflows.{
  ArticleCompiler,
  CompileArticle,
  CompiledArticles,
  CompileEvidence,
  FilterInferrer,
  ResearchStorage,
  ReviewPanel,
  ReviewPanelist
}
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

trait CompileWorkflowContract extends FunSuite:
  import CompileWorkflowContract.{*, given}

  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A

  test("compile-article extracts each source, drafts, waits for a person, then writes, chains a review and links"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted(extract = Vector(tinClaim, wreckClaim), draft = Vector(drafted(created))))
      val (run, waiting) = rig.started(createParams, RunJobs.Dry.No, goal = true)
      assertEquals(waiting.state, RunState.Waiting, waiting.row.observed.toString)
      assertEquals(rig.names(run), Vector("snapshot", "filter", "extract-1", "extract-2", "evidence", "draft"))
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      assertEquals(opened.proposed.kind, Approval.Kind("article-publish"))
      assertEquals(opened.proposed.subject, Subject("zq-tin"))
      assertEquals(opened.state, DecisionState.Open)
      value(StoredProposals().read(opened)) match
        case ApprovalService.Content.Subject(Proposal.Published(draft)) =>
          assertEquals(draft.cited, Vector(Subject("zq2019_tin"), Subject("zq2020_wreck")))
          assertEquals(draft.mode.shown, "create")
        case ApprovalService.Content.Subject(
              Proposal.Filter(_) | Proposal.Articles(_) | Proposal.Hint(_)
            ) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
          fail("the approval carries the draft")
      assertEquals(value(world.articles.load(slug)), None)
      val done = rig.decided(run, opened.id, ApprovalService.Decision.Approve)
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(
        rig.names(run).drop(6),
        Vector("approve", "write", "review", "close")
      )
      val article = value(world.articles.load(slug)).getOrElse(fail("the article is written"))
      assert(article.body.shown.contains("Tin reached the Aegean by sea [[zq2019_tin]]"), article.body.shown)
      assertEquals(article.filter.map(_.topics), Some(Vector(Article.Filter.Topic("zqtin"))))
      val child = value(world.storage.runs.listed)
        .find(_.row.specification.parent.contains(run.row.id))
        .getOrElse(fail("a review-article run is chained"))
      assertEquals(child.row.pipeline, RunJobs.Pipeline("review-article"))
      assertEquals(child.row.target.shown, "zq-tin")
      assertEquals(child.row.specification.origin, Some(RunJobs.Origin("run")))
      assertEquals(child.row.specification.goal, Some(RunJobs.Goal("zq-goal")))
      assertEquals(value(RunOptionsParser.read(child.row.params)).fix, Some(RunOptions.Switch.On))
      val linked = value(world.goals.snapshot).goals.find(_.goal.slug == Goal.Slug("zq-goal")).toVector.flatMap(_.links)
      assertEquals(linked.map(link => (link.kind, link.ref)), Vector((Goal.Link.Kind.Article, Subject("zq-tin"))))
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      assert(
        logged.exists(_.startsWith("compile-article [[zq-tin]]: compiled a new article from 2 source(s); review run ")),
        logged.mkString("\n")
      )
      assertEquals(rig.asked.get().map(_._1), Vector("extract", "extract", "draft"))
      val offered = rig.asked.get().map((kind, request) => kind -> request.tools.map(_.name))
      assertEquals(
        offered,
        Vector("extract" -> Vector.empty, "extract" -> Vector.empty, "draft" -> Vector(ToolName("check_edits")))
      )
    }

  test("the self-check sends a draft with an uncited paragraph back with the reason; the next one waits"):
    withWorld { world =>
      seed(world)
      val rig = Rig(
        world,
        Scripted(
          extract = Vector(tinClaim, wreckClaim),
          draft = Vector(drafted(created + "\n\nA paragraph without any source at all."), drafted(created))
        )
      )
      val (_, waiting) = rig.started(createParams, RunJobs.Dry.No)
      assertEquals(waiting.state, RunState.Waiting)
      val drafts = rig.asked.get().filter(_._1 == "draft").map(_._2)
      assertEquals(drafts.size, 2)
      assert(
        drafts.lastOption.exists(_.messages.exists {
          case Message.User(text) => text.shown.contains("a paragraph cites no source")
          case Message.Assistant(_, _) | Message.ToolResult(_, _, _) => false
        })
      )
    }

  test("a dry compile run opens no approval, writes nothing, starts no review and keeps what it would write"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted(extract = Vector(tinClaim, wreckClaim), draft = Vector(drafted(created))))
      val (run, done) = rig.started(createParams, RunJobs.Dry.Yes)
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      assertEquals(value(world.articles.load(slug)), None)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      assert(value(world.storage.runs.listed).forall(!_.row.specification.parent.contains(run.row.id)))
      val approve = value(world.storage.journal.attempts(run.row.id)).filter(_.checkpoint.name.shown == "approve")
      assert(approve.exists(_.wouldWrite.nonEmpty))
    }

  test("a rejected draft is not written, starts no review, and the log says why"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted(extract = Vector(tinClaim, wreckClaim), draft = Vector(drafted(created))))
      val (run, _) = rig.started(createParams, RunJobs.Dry.No)
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      val done = rig.decided(run, opened.id, ApprovalService.Decision.Reject)
      assertEquals(done.state, RunState.Done)
      assertEquals(value(world.articles.load(slug)), None)
      assert(value(world.storage.runs.listed).forall(!_.row.specification.parent.contains(run.row.id)))
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      assert(logged.exists(_.contains("nothing written — the draft was rejected")), logged.mkString("\n"))
    }

  test("extending reads only the new source; a write while it waits drops the section and leaves a task"):
    withWorld { world =>
      seed(world)
      val _ = value(
        world.writing.put(slug, existing, WritingService.Gate.Lenient, summon[Creator])(using
          Granted.ResearchWrite(Principal.Local)
        )
      )
      val rig =
        Rig(world, Scripted(extract = Vector(wreckClaim), draft = Vector(drafted(appended, Some("## Disagreements")))))
      val (run, waiting) = rig.started(RunJobs.Document("""{"topics":["zqtin"]}"""), RunJobs.Dry.No)
      assertEquals(waiting.state, RunState.Waiting, waiting.row.observed.toString)
      assertEquals(rig.asked.get().map(_._1), Vector("extract", "draft"))
      val theirs = value(
        world.writing.patch(slug, rewritten, WritingService.Gate.Lenient, summon[Creator])(using
          Granted.ResearchWrite(Principal.Local)
        )
      )
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      val done = rig.decided(run, opened.id, ApprovalService.Decision.Approve)
      assertEquals(
        done.state,
        RunState.Done,
        value(world.storage.journal.attempts(run.row.id))
          .map(attempt => s"${attempt.checkpoint.name.shown} ${attempt.error.toString}")
          .mkString("\n")
      )
      assertEquals(value(world.articles.load(slug)).map(_.body), Some(theirs.body))
      assert(done.row.observed.warnings.exists(_.shown.contains("NOT appended")), done.row.observed.warnings.toString)
      assert(value(world.queues.listed(QueueItem.List.Tasks)).exists(_.text.shown.contains("[[zq-tin]]")))
      assert(value(world.storage.runs.listed).forall(!_.row.specification.parent.contains(run.row.id)))
    }

  test("extending, approved in time, appends under the named heading and records the run's filter"):
    withWorld { world =>
      seed(world)
      val _ = value(
        world.writing.put(slug, existing, WritingService.Gate.Lenient, summon[Creator])(using
          Granted.ResearchWrite(Principal.Local)
        )
      )
      val rig =
        Rig(world, Scripted(extract = Vector(wreckClaim), draft = Vector(drafted(appended, Some("## Disagreements")))))
      val (run, _) = rig.started(RunJobs.Document("""{"topics":["zqtin"],"chainReview":false}"""), RunJobs.Dry.No)
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      assertEquals(rig.decided(run, opened.id, ApprovalService.Decision.Approve).state, RunState.Done)
      val body = value(world.articles.load(slug)).map(_.body.shown).getOrElse(fail("article"))
      assert(
        body.indexOf("The wreck dates") > body.indexOf("## Disagreements") &&
          body.indexOf("The wreck dates") < body.indexOf("## Open questions"),
        body
      )
      assertEquals(
        value(world.articles.load(slug)).flatMap(_.filter).map(_.topics),
        Some(Vector(Article.Filter.Topic("zqtin")))
      )
      assert(value(world.articles.versions(slug, Article.Version.Most(5))).nonEmpty, "the previous text is kept")
      assert(value(world.storage.runs.listed).forall(!_.row.specification.parent.contains(run.row.id)))
    }

  test("a new article without a title or a filter is refused when the run is started; an existing one needs neither"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted())
      assertEquals(
        rig.admitted(RunJobs.Document("""{"topics":["zqtin"]}""")).left.map(_.toVector),
        Left(Vector(CompileArticle.Refused.Untitled(slug)))
      )
      assertEquals(
        rig.admitted(RunJobs.Document("""{"title":"Tin"}""")).left.map(_.toVector),
        Left(Vector(CompileArticle.Refused.Unfiltered(slug)))
      )
      assertEquals(value(world.storage.runs.listed), Vector.empty)
      val _ = value(
        world.writing.put(slug, existing, WritingService.Gate.Lenient, summon[Creator])(using
          Granted.ResearchWrite(Principal.Local)
        )
      )
      assert(rig.admitted(RunJobs.Document("{}")).isRight)
    }

  test("a master compile run paused after extract-1 continues at extract-2 without asking for extract-1 again"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted(extract = Vector(wreckClaim), draft = Vector(drafted(created))))
      val run = rig.paused(createParams, pausedAfterFirstExtract)
      val waiting = rig.resumed(run)
      assertEquals(waiting.state, RunState.Waiting, waiting.row.observed.toString)
      assertEquals(rig.asked.get().map(_._1), Vector("extract", "draft"))
      assertEquals(rig.names(run), Vector("snapshot", "filter", "extract-1", "extract-2", "evidence", "draft"))
      assertEquals(rig.seqs(run), Vector(1, 2, 3, 4, 5, 6))
      val evidence = rig.evidence(run)
      assertEquals(evidence.used, Vector(Citekey("zq2019_tin"), Citekey("zq2020_wreck")))
    }

  test(
    "L2: a compile run waiting on master's open publish approval, approved on next, writes once and chains a review"
  ):
    resumedFromMaster(MasterWaitingRuns.Stop.Open)

  test("L2: a compile run waiting on master's open publish approval, rejected on next, writes nothing"):
    resumedFromMaster(MasterWaitingRuns.Stop.Open, ApprovalService.Decision.Reject)

  test("L2: a compile run master approved and re-queued writes on next once"):
    resumedFromMaster(MasterWaitingRuns.Stop.Woken(ApprovalService.Decision.Approve, ApprovalService.Note("publish")))

  private def resumedFromMaster(
      stop: MasterWaitingRuns.Stop,
      onNext: ApprovalService.Decision = ApprovalService.Decision.Approve
  ): Unit =
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Scripted())
      val left = rig.waitingByMaster(stop)
      val opened = value(world.approvals.snapshot) match
        case Vector(only) => only
        case other        => fail(s"master's one approval, not ${other.size}")
      assertEquals(opened.proposed.seq, Some(Checkpoint.Seq(7)))
      assertEquals(opened.proposed.kind, Approval.Kind("article-publish"))
      val done = stop match
        case MasterWaitingRuns.Stop.Open =>
          val _ = value(rig.engine.resumeDue(rig.lease))
          assertEquals(value(world.storage.runs.found(left.row.id)).state, RunState.Waiting)
          assertEquals(rig.names(left).size, 6)
          rig.decided(left, opened.id, onNext)
        case MasterWaitingRuns.Stop.Decided(_, _) | MasterWaitingRuns.Stop.Woken(_, _) =>
          val _ = value(rig.engine.resumeDue(rig.lease))
          rig.resumed(left)
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(rig.asked.get(), Vector.empty)
      assertEquals(
        rig.names(left),
        Vector(
          "snapshot",
          "filter",
          "extract-1",
          "extract-2",
          "evidence",
          "draft",
          "approve",
          "write",
          "review",
          "close"
        )
      )
      assertEquals(rig.seqs(left), Vector(1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
      val settled = value(world.approvals.snapshot) match
        case Vector(only) => only
        case other        => fail(s"no second approval, not ${other.size}")
      assertEquals(settled.id, opened.id)
      val approved = stop.decided(onNext) == ApprovalService.Decision.Approve
      assertEquals(settled.state, if approved then DecisionState.Approved else DecisionState.Rejected)
      val children = value(world.storage.runs.listed).filter(_.row.specification.parent.contains(left.row.id))
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      if approved then
        val article = value(world.articles.load(slug)).getOrElse(fail("the article is written"))
        assert(article.body.shown.contains("Tin reached the Aegean by sea [[zq2019_tin]]"), article.body.shown)
        assertEquals(children.map(_.row.pipeline), Vector(RunJobs.Pipeline("review-article")))
        val linked =
          value(world.goals.snapshot).goals.find(_.goal.slug == Goal.Slug("zq-goal")).toVector.flatMap(_.links)
        assertEquals(linked.map(link => (link.kind, link.ref)), Vector((Goal.Link.Kind.Article, Subject("zq-tin"))))
        assertEquals(logged.count(_.startsWith("compile-article [[zq-tin]]: compiled a new article")), 1)
      else
        assertEquals(value(world.articles.load(slug)), None)
        assertEquals(children, Vector.empty)
        assert(logged.exists(_.contains("nothing written — the draft was rejected")), logged.mkString("\n"))
      val _ = value(rig.engine.resumeDue(rig.lease))
      assertEquals(rig.names(left).size, 10)
      assertEquals(
        value(world.storage.runs.listed).count(_.row.specification.parent.contains(left.row.id)),
        children.size
      )
    }

object CompileWorkflowContract:
  private given Creator = Creator.unrecorded
  def value[A](answer: Either[Problems, A]): A = ResearchWorkflowContract.value(answer)

  def slug: Slug = Slug("zq-tin")

  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def json(text: String): String =
    "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

  def createParams: RunJobs.Document = RunJobs.Document("""{"title":"Tin","kind":"concept","topics":["zqtin"]}""")

  def created: String =
    "Tin reached the Aegean by sea [[zq2019_tin]].\n\n## Disagreements\n\nThe wreck dates to 1300 BCE [[zq2020_wreck]].\n\n" +
      "## Open questions\n\nThe mines are unknown [[zq2019_tin]]."

  def appended: String = "The wreck dates to 1300 BCE [[zq2020_wreck]]."

  def drafted(body: String, section: Option[String] = None): String =
    s"""{"title":"Tin","summary":"Where the Aegean's tin came from.","body":${json(body)},""" +
      s""""section":${section.fold("null")(json)},"reasons":[]}"""

  def tinClaim: String =
    """{"relevant":true,"reason":"the tin trade","claims":[{"claim":"tin came by sea","quote":"Tin reached the Aegean by sea from Central Asia.",""" +
      """"date":null,"place":"Aegean","confidence":"high"}]}"""

  def wreckClaim: String =
    """{"relevant":true,"reason":"the wreck's date","claims":[{"claim":"the wreck is of 1300 BCE","quote":"The wreck dates to 1300 BCE.",""" +
      """"date":"1300 BCE","place":null,"confidence":"medium"}]}"""

  private def source(summary: String): Put =
    ApprovalEffectsContract.source
      .modify(_.status)
      .setTo(Some(Source.Status.Current))
      .modify(_.topics)
      .setTo(Vector(Source.Topic("zqtin")))
      .modify(_.summary)
      .setTo(Some(Source.Summary.lift.carried(Typed.of(summary))))

  def seed(world: ResearchWorkflowContract.World): Unit =
    Vector(
      Citekey("zq2019_tin") -> "Tin reached the Aegean by sea from Central Asia.",
      Citekey("zq2020_wreck") -> "The wreck dates to 1300 BCE."
    ).foreach { (key, summary) =>
      val _ = value(
        world.sources.put(key, source(summary), summon[Creator])(using Granted.LibraryWrite(Principal.Local))
      )
    }
    val _ = value(
      world.goalRecords.put(
        Goal.Slug("zq-goal"),
        GoalRecordService.Put(
          Goal.Title("Tin"),
          Goal.Status.Planned,
          None,
          Vector.empty,
          Vector.empty,
          start = None,
          end = None,
          parent = None
        )
      )
    )

  def existing: Article.Put.Asked = Article.Put.Asked(
    title = Article.Title("Tin"),
    kind = Article.Kind.Word("concept"),
    body = Article.Body(
      "Tin reached the Aegean by sea [[zq2019_tin]].\n\n## Disagreements\n\nNone recorded [[zq2019_tin]].\n\n" +
        "## Open questions\n\nOpen [[zq2019_tin]]."
    ),
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    start = None,
    end = None,
    filter = None,
    reasons = Vector.empty
  )

  def rewritten: Article.Patch.Asked = Article.Patch.Asked(
    title = None,
    summary = None,
    body = Some(
      Article.Body(
        "Tin reached the Aegean by sea [[zq2019_tin]].\n\n## Disagreements\n\nNothing recorded [[zq2019_tin]].\n\n" +
          "## Open questions\n\nOpen [[zq2019_tin]]."
      )
    ),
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

  final case class Seeded(name: Checkpoint.Name, document: Checkpoint.Output)

  private def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(Typed.of(document))

  private def fact(citekey: String): String =
    s"""{"citekey":"$citekey","title":"Proposed source","year":null,"status":"current"}"""

  def pausedAfterFirstExtract: Vector[Seeded] = Vector(
    Seeded(
      Checkpoint.Name("snapshot"),
      output(
        """{"slug":"zq-tin","mode":"create","title":"Tin","kind":"concept","body":"","updatedAt":null,"query":null,""" +
          """"topics":["zqtin"],"tags":[],"filter":{"to":null,"from":null,"tags":[],"query":null,"places":[],""" +
          """"status":[],"topics":["zqtin"],"authors":[],"extraQueries":[]},"reasons":[]}"""
      )
    ),
    Seeded(
      Checkpoint.Name("filter"),
      output(
        s"""{"filter":"search {topics:[zqtin]}","total":2,"sources":[${fact("zq2019_tin")},""" +
          s"""${fact("zq2020_wreck")}],"toExtract":["zq2019_tin","zq2020_wreck"]}"""
      )
    ),
    Seeded(
      Checkpoint.Name("extract-1"),
      output(
        """{"citekey":"zq2019_tin","claims":[{"citekey":"zq2019_tin","claim":"tin came by sea",""" +
          """"quote":"Tin reached the Aegean by sea from Central Asia.","date":null,"place":"Aegean",""" +
          """"confidence":"high","ratio":1.0}],"notUsed":null}"""
      )
    )
  )

  private def masterDraft: String =
    s"""{"slug":"zq-tin","mode":"create","title":"Tin","kind":"concept","text":${json(created)},""" +
      """"summary":"Where the Aegean's tin came from.","section":null,"cited":["zq2019_tin","zq2020_wreck"],""" +
      """"notUsed":[],"problems":[],"filter":"search {topics:[zqtin]}","reasons":[]}"""

  def waitingAtApproval: Vector[Seeded] = pausedAfterFirstExtract ++ Vector(
    Seeded(
      Checkpoint.Name("extract-2"),
      output(
        """{"citekey":"zq2020_wreck","claims":[{"citekey":"zq2020_wreck","claim":"the wreck is of 1300 BCE",""" +
          """"quote":"The wreck dates to 1300 BCE.","date":"1300 BCE","place":null,"confidence":"medium",""" +
          """"ratio":1.0}],"notUsed":null}"""
      )
    ),
    Seeded(
      Checkpoint.Name("evidence"),
      output(
        s"""{"filter":"search {topics:[zqtin]}","total":2,"sources":[${fact("zq2019_tin")},${fact(
            "zq2020_wreck"
          )}],""" +
          """"claims":{"zq2019_tin":1,"zq2020_wreck":1},"edges":[],"disputed":[],"notUsed":[]}"""
      )
    ),
    Seeded(Checkpoint.Name("draft"), output(masterDraft))
  )

  final case class Scripted(extract: Vector[String] = Vector.empty, draft: Vector[String] = Vector.empty)

  final class Rig(world: ResearchWorkflowContract.World, scripted: Scripted) extends SharedCapability:
    val asked: SharedState[Vector[(String, ModelTurn.Request)]] = SharedState(Vector.empty)
    private val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    private val proposals = StoredProposals()
    private val settlement = ApprovalSettlement(
      proposals,
      Vector(FilterEffect(proposals, world.articles, world.writing, authorizer)),
      ResearchAnswers()
    )
    private val settings = Live.fixed(
      CompileArticle.Settings(
        maxSources = CompileEvidence.Count(20),
        recordChars = CompileEvidence.Count(12000),
        maxClaims = CompileEvidence.Count(12),
        draftMaxTokens = ToolLoop.MaxTokens(4096),
        review = CompileArticle.Review.Chained,
        minRatio = ReviewPanel.MinRatio(0.9),
        reasonChars = ReviewPanel.Count(500),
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
    private val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("compile-fixture"))
    private val shapes: Vector[(String, Answer.Shape)] = Vector(
      "extract" -> ReviewPanelist.shape[CompileAnswer.Extract],
      "draft" -> ReviewPanelist.shape[CompileAnswer.Draft]
    )
    private val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val kind = shapes.find(_._2 == request.answer).fold("unknown")(_._1)
          val seen = asked.updateAndGet(_ :+ (kind -> request)).count(_._1 == kind)
          val answers = if kind == "extract" then scripted.extract else scripted.draft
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
    private val codecs = ResearchStorage.compileArticle(ApprovalCheckpoint.codec)
    private val formatting = FormattingService(
      FormattingService.Site(world.articles, world.sources, MarkdownParser.tables, world.clock)
    )
    private val drafts = DraftService(DraftService.Site(world.articles, world.sources, formatting))
    private val selection = new FilterInferrer.Selection:
      def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, ModelRef] = Right(ref)
    private val canonical =
      value(CanonicalFiles.bundledSource(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector))
    private val running = SharedState(Option.empty[(Engine, Lease)])
    private val children = new CompileArticle.Children:
      def started(parent: RunService.Record, child: RunService.Request)(using
          Creator
      ): Either[Problems, RunService.Record] =
        running.get() match
          case Some((engine, lease)) => engine.start(lease, child)
          case None                  => Left(NonEmptyVector.one(RunControllers.Refused.Unavailable))
    private val program = CompileArticle(
      CompiledArticles(
        settings,
        RunOptionsParser,
        CompiledArticles.Site(
          world.articles,
          world.writing,
          world.search,
          world.citations,
          proposals,
          world.queues,
          world.goalRecords,
          authorizer
        ),
        children,
        world.clock
      ),
      ArticleCompiler(
        canonical,
        ArticleCompiler.Answers(
          extract = JsonAnswer.of[CompileAnswer.Extract](ReviewPanelist.shape[CompileAnswer.Extract]),
          extractRaw = JsonCheckpoint.of[CompileAnswer.Extract],
          draft = JsonAnswer.of[CompileAnswer.Draft](ReviewPanelist.shape[CompileAnswer.Draft]),
          draftRaw = JsonCheckpoint.of[CompileAnswer.Draft]
        ),
        codecs,
        settings,
        selection,
        RunOptionsParser,
        ArticleCompiler.Site(world.sources, drafts, authorizer)
      ),
      codecs
    )
    private val review = new RunProgram:
      def pipeline: RunJobs.Pipeline = RunJobs.Pipeline("review-article")
      def version: RunJobs.Version = RunJobs.Version(6)
      def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
          Creator
      ): Either[RunSteps.Halt, Unit] = Right(())
    private val spending = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(
        Spending(
          Budgets(
            Budgets.Usd.lift.carried(Price.Usd.none),
            Budgets.Usd.lift.carried(Price.Usd.none),
            Budgets.PerRun(Budgets.Usd.lift.carried(Price.Usd.none), Usage.Tokens.none),
            ReservingClient.Weight.lift.carried(Price.Usd.none),
            Usage.Tokens.none
          ),
          Vector.empty,
          Vector.empty,
          value(Price.Spec.prices(Price.Spec("compile-fixture=0/0"))),
          PlanPool.Logins.plans
        )
      )
    private val composition =
      TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    private val registry: AgentRegistry^ = composition.agentRegistryWith(None)
    private val programs = RunPrograms(
      Vector(program, review),
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] = Right(Principal.Local)
      ,
      registry.contributions,
      authorizer,
      StepTokens(
        RunTokens(world.clock, Random(83L), SharedState(Vector.empty)),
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
      value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("compile:1"), Lease.Ttl(300L)))
    running.set(Some((engine, lease)))

    private def queued(params: RunJobs.Document, dry: RunJobs.Dry, goal: Boolean): RunService.Record =
      value(
        engine.start(
          lease,
          RunService.Request(
            RunJobs.Pipeline("compile-article"),
            RunJobs.Target.lift.carried(slug),
            params,
            dry,
            starter = Some(Principal.Local),
            specification = RunJobs.Specification.empty
              .modify(_.goal)
              .setTo(Option.when(goal)(RunJobs.Goal("zq-goal")))
              .modify(_.origin)
              .setTo(Some(RunJobs.Origin("person")))
          )
        )
      )

    def admitted(params: RunJobs.Document): Either[Problems, RunService.Record] =
      engine.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("compile-article"),
          RunJobs.Target.lift.carried(slug),
          params,
          RunJobs.Dry.No,
          starter = Some(Principal.Local)
        )
      )

    def started(
        params: RunJobs.Document,
        dry: RunJobs.Dry,
        goal: Boolean = false
    ): (RunService.Record, RunService.Record) =
      val run = queued(params, dry, goal)
      (run, value(engine.execute(lease, run.row.id)))

    def decided(run: RunService.Record, id: Approval.Id, decision: ApprovalService.Decision): RunService.Record =
      val _ = value(
        world.approvals.decide(id, decision, None)(settlement)(using
          Granted.ResearchWrite(Principal.Local),
          summon[Creator]
        )
      )
      value(engine.resumeDue(lease))
      value(engine.execute(lease, run.row.id))

    def paused(params: RunJobs.Document, seeded: Vector[Seeded]): RunService.Record =
      val run = queued(params, RunJobs.Dry.No, goal = false)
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
              kind = if step.name.shown.startsWith("extract") then StepAttempt.Kind.Model else StepAttempt.Kind.Code,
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

    def waitingByMaster(stop: MasterWaitingRuns.Stop): RunService.Record =
      value(
        world.master.left(
          world.storage,
          world.approvals,
          lease,
          MasterWaitingRuns.Run(
            RunService.Request(
              RunJobs.Pipeline("compile-article"),
              RunJobs.Target.lift.carried(slug),
              createParams,
              RunJobs.Dry.No,
              specification = RunJobs.Specification.empty
                .modify(_.version)
                .setTo(Some(RunJobs.Version(2)))
                .modify(_.targetKind)
                .setTo(Some(RunJobs.TargetKind("article")))
                .modify(_.goal)
                .setTo(Some(RunJobs.Goal("zq-goal")))
                .modify(_.origin)
                .setTo(Some(RunJobs.Origin("manager")))
            ),
            waitingAtApproval.zipWithIndex.map { (step, index) =>
              val model = step.name.shown.startsWith("extract") || step.name.shown == "draft"
              MasterWaitingRuns.Recorded(
                Checkpoint(Checkpoint.Seq.lift.carried(Count.of(index + 1)), step.name, StepState.Done, step.document),
                if model then StepAttempt.Kind.Model else StepAttempt.Kind.Code,
                Option.when(model)(ModelRef.Wire("local:compile-fixture"))
              )
            },
            MasterWaitingRuns.Opened(
              Checkpoint.Seq(7),
              Approval.Kind("article-publish"),
              Subject("zq-tin"),
              ApprovalService.Payload.lift.carried(Typed.of(masterDraft))
            ),
            stop
          )
        )
      )

    def names(run: RunService.Record): Vector[String] = done(run).map(_.checkpoint.name.shown)

    def seqs(run: RunService.Record): Vector[Int] = done(run).map(attempt => Count.number(attempt.checkpoint.seq))

    def evidence(run: RunService.Record): CompileEvidence.Evidence =
      done(run)
        .find(_.checkpoint.name.shown == "evidence")
        .flatMap(attempt => codecs.evidence.read(attempt.checkpoint.output).toOption)
        .getOrElse(throw AssertionError("the evidence checkpoint reads"))

    private def done(run: RunService.Record): Vector[StepAttempt] =
      value(world.storage.journal.attempts(run.row.id))
        .filter(_.checkpoint.state == StepState.Done)
        .sortBy(attempt => Count.number(attempt.checkpoint.seq))

  private object Count extends Newtype[Int, Pure]:
    def of(number: Int): T = carry(number)
    def number(seq: Checkpoint.Seq): Int = unwrap(lift.carried(seq))
