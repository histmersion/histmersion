package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, DecisionState, StoredProposals}
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, SourceProposalEffect}
import domain.library.citations.{Articles, CitationService, Cited, Edge}
import domain.library.formatting.MarkdownParser
import domain.library.sources.{Put, Source, SourceService}
import domain.research.articles.{Article, ArticleService, FilterEffect, FormattingService, Slug, WritingService}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedTransactor
import util.identity.Ids
import util.nonempty.NonEmptyVector

import java.util.Random

abstract class ApprovalEffectsContract extends ApprovalReplayContract:
  import ApprovalEffectsContract.*
  protected def withWorld[A](use: World => A): A
  private given Creator = ApprovalServiceContract.creator
  private inline given granted: Granted[Permission.ResearchWrite] = Granted.ResearchWrite(Principal.Local)

  private def opened(
      world: World,
      current: Option[OpenWork.Text] = None,
      payload: ApprovalService.Payload = proposed
  ): ApprovalService.Record =
    val _ = world.sources
      .put(key, source, summon[Creator])(using
        Granted.LibraryWrite(Principal.Local)
      )
      .fold(problems => fail(problems.toString), identity)
    world.approvals
      .open(
        ApprovalService.Proposed(
          Approval.Kind("status-change"),
          Subject("zzapproval"),
          None,
          None,
          payload,
          ApprovalService.Details(
            citekey = Some(Subject("zzapproval")),
            status = Some(OpenWork.Text("debunked")),
            current = current,
            edgeKind = None,
            target = None
          )
        )
      )
      .fold(problems => fail(problems.toString), identity)

  test("the source owner's status effect applies once through its service"):
    withWorld { world =>
      val row = opened(world)
      val result =
        world.approvals.decide(row.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = true))
      assertEquals(result.map(_.state), Right(DecisionState.Approved))
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Debunked))
      assert(
        world.approvals
          .decide(row.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = true))
          .isLeft
      )
    }

  test("an approval grant cannot substitute for the owner's library-write grant"):
    withWorld { world =>
      val row = opened(world)
      val result =
        world.approvals.decide(row.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = false))
      assertEquals(result.map(_.state), Right(DecisionState.Failed))
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Unassessed))
    }

  test("a stale subject fails without applying a status change"):
    withWorld { world =>
      val row = opened(world, current = Some(OpenWork.Text("current")))
      assertEquals(
        world.approvals
          .decide(row.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = true))
          .map(_.state),
        Right(DecisionState.Failed)
      )
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Unassessed))
    }

  test("corrupt stored proposal data settles failed rather than approved"):
    withWorld { world =>
      val row = opened(world, payload = ApprovalService.Payload("{}"))
      assertEquals(
        world.approvals
          .decide(row.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = true))
          .map(_.state),
        Right(DecisionState.Failed)
      )
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Unassessed))
    }

  test("an edge proposal applies only its edge, and a status proposal only its status"):
    withWorld { world =>
      val writer = Granted.LibraryWrite(Principal.Local)
      val _ = world.sources
        .put(key, source, summon[Creator])(using writer)
        .fold(problems => fail(problems.toString), identity)
      val target = Citekey("zzapproval-target")
      val _ = world.sources
        .put(target, source, summon[Creator])(using writer)
        .fold(problems => fail(problems.toString), identity)
      val edge = world.approvals
        .open(
          ApprovalService.Proposed(
            Approval.Kind("edge"),
            Subject("zzapproval"),
            None,
            None,
            ApprovalService.Payload(
              """{"kind":"edge","citekey":"zzapproval","status":"debunked","edgeKind":"challenges","target":"zzapproval-target","evidence":"checked","quote":null}"""
            ),
            ApprovalService.Details(
              citekey = Some(Subject("zzapproval")),
              status = Some(OpenWork.Text("debunked")),
              current = None,
              edgeKind = Some(OpenWork.Text("challenges")),
              target = Some(Subject("zzapproval-target"))
            )
          )
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        world.approvals
          .decide(edge.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = true))
          .map(_.state),
        Right(DecisionState.Approved)
      )
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Unassessed))
      assertEquals(world.sources.edges(key).map(_.resolved.map(_.kind)), Right(Vector(Edge.Kind.Challenges)))
      assertEquals(world.sources.edges(key).map(_.resolved.map(_.to)), Right(Vector(target)))
      val status = world.approvals
        .open(
          ApprovalService.Proposed(
            Approval.Kind("status-change"),
            Subject("zzapproval"),
            None,
            None,
            ApprovalService.Payload(
              """{"kind":"status-change","citekey":"zzapproval","status":"debunked","edgeKind":"refutes","target":"zzapproval-target","evidence":"checked","quote":null}"""
            ),
            ApprovalService.Details(
              citekey = Some(Subject("zzapproval")),
              status = Some(OpenWork.Text("debunked")),
              current = None,
              edgeKind = Some(OpenWork.Text("refutes")),
              target = Some(Subject("zzapproval-target"))
            )
          )
        )
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        world.approvals
          .decide(status.id, ApprovalService.Decision.Approve, None)(effects(world, libraryWrite = true))
          .map(_.state),
        Right(DecisionState.Approved)
      )
      assertEquals(world.sources.get(key).map(_.status), Right(Source.Status.Debunked))
      assertEquals(world.sources.edges(key).map(_.resolved.map(_.kind)), Right(Vector(Edge.Kind.Challenges)))
    }

  private def article(world: World): Article =
    world.writing
      .put(
        Slug("zzarticle"),
        Article.Put.Asked(
          title = Article.Title("Coverage"),
          kind = Article.Kind.Word("myth"),
          body = Article.Body("Kept body"),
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
      .fold(problems => fail(problems.toString), identity)

  private def filter(world: World): ApprovalService.Record =
    world.approvals
      .open(
        ApprovalService.Proposed(
          Approval.Kind("article-filter"),
          Subject("zzarticle"),
          None,
          None,
          ApprovalService.Payload(
            """{"slug":"zzarticle","filter":{"query":null,"topics":["tin"],"tags":[],"status":[],"places":[],"authors":[],"from":-1200,"to":-1100,"extraQueries":[]},"rationale":"checked","total":1,"cited":0,"citedIn":0,"missed":[],"sample":[]}"""
          ),
          ApprovalService.Details.empty
        )
      )
      .fold(problems => fail(problems.toString), identity)

  test("the article owner publishes a validated coverage filter with the final decision"):
    withWorld { world =>
      val before = article(world)
      val row = filter(world)
      assertEquals(
        world.approvals.decide(row.id, ApprovalService.Decision.Approve, None)(filterEffects(world)).map(_.state),
        Right(DecisionState.Approved)
      )
      assertEquals(
        world.articles.load(before.slug).map(_.flatMap(_.filter).map(_.topics)),
        Right(Some(Vector(Article.Filter.Topic("tin"))))
      )
      assertEquals(world.articles.load(before.slug).map(_.map(_.body)), Right(Some(before.body)))
    }

  test("an outer refusal rolls back the article filter, its version and the final decision"):
    withWorld { world =>
      val before = article(world)
      val versions = world.articles.versions(before.slug, Article.Version.Most(100))
      val row = filter(world)
      val refused = world.shared.atomically {
        val _ = world.approvals
          .decide(row.id, ApprovalService.Decision.Approve, None)(filterEffects(world))
          .fold(problems => fail(problems.toString), identity)
        Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(row.id)))
      }
      assert(refused.isLeft)
      assertEquals(world.articles.load(before.slug), Right(Some(before)))
      assertEquals(world.articles.versions(before.slug, Article.Version.Most(100)), versions)
      assertEquals(world.approvals.found(row.id).map(_.state), Right(DecisionState.Open))
    }

object ApprovalEffectsContract:
  def source: Put = Put(
    title = Source.Title("Proposed source"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = Some(Source.Status.Unassessed),
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector.empty,
    edges = Vector.empty
  )
  final case class World(
      approvals: ApprovalService,
      sources: SourceService,
      articles: ArticleService,
      writing: WritingService,
      shared: SharedTransactor
  )
  def key: Citekey = Citekey("zzapproval")
  def proposed: ApprovalService.Payload = ApprovalService.Payload(
    """{"kind": "status-change", "citekey": "zzapproval", "status": "debunked", "edgeKind": null, "target": null, "evidence": "checked", "quote": null}"""
  )
  def effects(world: World, libraryWrite: Boolean): ApprovalService.Effects =
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if libraryWrite then Set(Grant.LibraryWrite.name) else Set.empty)
    val proposals = StoredProposals()
    val effect = SourceProposalEffect(ApprovalEffect.Subject("status-change"), proposals, world.sources, authorizer)
    new ApprovalService.Effects:
      def validate(record: ApprovalService.Record): Either[Problems, Unit] = proposals.read(record).map(_ => ())
      def apply(
          record: ApprovalService.Record
      )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] = effect(record)
      def failed(problems: Problems): ApprovalService.Result =
        val _ = problems.toVector.map(problem => ResearchAnswers().wire(problem).text.shown)
        ApprovalService.Result("owner refused")

  def citationSite(sources: SourceService): CitationService.Site =
    CitationService.Site(sources, Articles.none, depth = Cited.Graph.Depth(1), deepest = Cited.Graph.Depth(1))

  def writingSite(articles: ArticleService, sources: SourceService, citations: CitationService): WritingService.Site =
    WritingService.Site(
      articles = articles,
      sources = sources,
      citations = citations,
      formatting = FormattingService(
        FormattingService.Site(articles, sources, MarkdownParser.tables, ApprovalServiceContract.clock)
      ),
      reasons = Article.Rationale.Chars(2000),
      ids = Ids(ApprovalServiceContract.clock, Random(19)),
      origin = TestDefaults.origin,
      clock = ApprovalServiceContract.clock
    )

  def filterEffects(world: World): ApprovalService.Effects =
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.ResearchWrite.name))
    val proposals = StoredProposals()
    val effect = FilterEffect(proposals, world.articles, world.writing, authorizer)
    new ApprovalService.Effects:
      def validate(record: ApprovalService.Record): Either[Problems, Unit] = proposals.read(record).map(_ => ())
      def apply(
          record: ApprovalService.Record
      )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] = effect(record)
      def failed(problems: Problems): ApprovalService.Result =
        val _ = problems.toVector.map(problem => ResearchAnswers().wire(problem).text.shown)
        ApprovalService.Result("owner refused")
