package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Deletion, Put, Rename, Source, SourceService}
import domain.research.articles.{Article, ArticleService, Critique, Slug}
import util.identity.{Ids, Record}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.Random

abstract class SourceReferralContract extends FunSuite:
  import SourceReferralContract.*

  protected def withWorld[A](refusing: Refusal)(use: World => A): A

  private def granted[A](refusing: Refusal)(work: World => (Granted.LibraryWrite, Granted.ResearchWrite) ?=> A): A =
    withWorld(refusing) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      seeded(world)
      work(world)
    }

  private def seeded(world: World)(using Granted.LibraryWrite, Granted.ResearchWrite): Unit =
    Vector(alpha, beta, eps, delta).foreach { citekey =>
      world.sources.put(citekey, written, manual).fold(problems => fail(problems.toString), _ => ())
    }
    val known = Vector(alpha, beta, eps, delta).map(citekey => citekey -> citekey).toMap
    val ids = Ids(TestComposition.clock, Random(61))
    Vector(walls, other, lost).foreach { sample =>
      val made = Article.Made(
        uid = ids.next[Record](),
        origin = TestComposition.origin,
        creator = manual,
        at = Article.Time.of(TestComposition.clock)
      )
      Article.Put
        .of(sample.asked, Article.Rationale.Chars(500))
        .flatMap(put => world.articles.written(put.written(sample.slug, known, made), manual))
        .fold(problems => fail(problems.toString), _ => ())
    }
    val stored = loaded(world, walls.slug)
    world.articles
      .patched(
        Article.Patched(
          slug = walls.slug,
          expected = stored.updated,
          written = None,
          changes = Vector(
            Critique.Change.Stated(
              src = alpha,
              dst = delta,
              text = Article.Rationale("The survey is lost."),
              by = Critique.Setter.person
            )
          ),
          at = stored.updated
        ),
        manual
      )
      .fold(problems => fail(problems.toString), _ => ())

  private def loaded(world: World, slug: Slug): Article =
    world.articles.load(slug).fold(problems => fail(problems.toString), identity).getOrElse(fail(s"no $slug"))

  private def versions(world: World, slug: Slug): Vector[Article.Body] =
    world.articles
      .versions(slug, Article.Version.Most(10))
      .fold(problems => fail(problems.toString), _.map(_.version.body))

  private def cited(world: World, slug: Slug): Vector[Article.Target] =
    world.articles.cites(slug).fold(problems => fail(problems.toString), identity)

  private def critiques(world: World): Vector[(Citekey, Citekey)] =
    world.articles
      .critiques(walls.slug)
      .fold(problems => fail(problems.toString), _.map(reason => (reason.src, reason.dst)))

  private def target(citekey: Citekey): Article.Target = Article.Target.lift.carried(citekey)

  test("a source rename retargets its articles' links, text and reasons, one version each; others keep theirs"):
    granted(Refusal.None) { world =>
      val before = loaded(world, other.slug)
      val done =
        world.sources.rename(citekey = alpha, to = moved, creator = manual).fold(p => fail(p.toString), identity)
      assertEquals(
        done.referred,
        Source.Referrer.Renamed(
          columns = Vector(
            Source.Referrer.Column(table = Source.Referrer.Table("article_links.target"), rows = Rename.Count(1))
          ),
          texts = Vector(Source.Referrer.Text(owner = Source.Referrer.Owner("zq_walls"), links = Rename.Count(5)))
        )
      )
      val rewritten = loaded(world, walls.slug)
      assertEquals(rewritten.body, renamed)
      assertEquals(rewritten.summary, Some(Article.Summary("On [[zqalpha1991_walls]].")))
      assertEquals(rewritten.reasons.keySet, Set(target(moved), target(delta)))
      assertEquals(versions(world, walls.slug), Vector(original))
      assertEquals(cited(world, walls.slug), Vector(target(moved), target(beta)))
      assertEquals(critiques(world), Vector(moved -> delta))
      assertEquals(loaded(world, other.slug), before)
      assertEquals(versions(world, other.slug), Vector.empty)
    }

  test("renaming back to the former citekey points the articles at it again, its short form written whole"):
    granted(Refusal.None) { world =>
      val there = world.sources.rename(citekey = alpha, to = moved, creator = manual)
      val back = world.sources.rename(citekey = moved, to = alpha, creator = manual)
      assert(there.isRight, there.toString)
      assert(back.isRight, back.toString)
      assertEquals(loaded(world, walls.slug).body, renamedBack)
      assertEquals(versions(world, walls.slug).size, 2)
      assertEquals(cited(world, walls.slug), Vector(target(alpha), target(beta)))
      assertEquals(critiques(world), Vector(alpha -> delta))
    }

  test("an article citing a source, by a short form too, refuses its delete; the dry run names it and the coverage"):
    granted(Refusal.None) { world =>
      val refused = world.sources.delete(citekey = eps, mode = Deletion.Mode.Apply, creator = manual)
      assertEquals(
        refused.left.map(_.toVector),
        Left(Vector(Deletion.Problem.Referenced(eps, Deletion.Kind.Article, Deletion.Rows(1))))
      )
      assert(world.sources.get(eps).isRight)
      val planned = world.sources
        .delete(citekey = eps, mode = Deletion.Mode.DryRun, creator = manual)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        planned.report.blockers,
        Vector(Deletion.Blocker(Deletion.Kind.Article, Deletion.Id("zq_lost"), Some(Deletion.Title("A lost report"))))
      )
      val covered = world.sources
        .delete(citekey = delta, mode = Deletion.Mode.DryRun, creator = manual)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(covered.report.blockers, Vector.empty)
      assertEquals(covered.report.coverage, Vector(Deletion.Coverage("zq_walls")))
      assertEquals(
        covered.report.counts.filter(_.part == Deletion.Part.CoverageReasons),
        Vector(Deletion.Count(Deletion.Part.CoverageReasons, Deletion.Rows(1)))
      )
    }

  test("deleting a source no article cites drops it from coverage and critique reasons, without a version"):
    granted(Refusal.None) { world =>
      val before = loaded(world, walls.slug)
      val done = world.sources.delete(citekey = delta, mode = Deletion.Mode.Apply, creator = manual)
      assert(done.isRight, done.toString)
      val after = loaded(world, walls.slug)
      assertEquals(after.reasons.keySet, Set(target(alpha)))
      assertEquals(after.body, before.body)
      assertNotEquals(after.updated, before.updated)
      assertEquals(versions(world, walls.slug), Vector.empty)
      assertEquals(critiques(world), Vector.empty)
    }

  test("a referrer failing after research's rolls the source and the articles back together"):
    granted(Refusal.AfterResearch) { world =>
      val walled = loaded(world, walls.slug)
      val linked = cited(world, walls.slug)
      assert(world.sources.rename(citekey = alpha, to = moved, creator = manual).isLeft)
      assert(world.sources.get(alpha).isRight)
      assertEquals(world.sources.current(moved), Right(None))
      assertEquals(loaded(world, walls.slug), walled)
      assertEquals(versions(world, walls.slug), Vector.empty)
      assertEquals(cited(world, walls.slug), linked)
      assertEquals(critiques(world), Vector(alpha -> delta))
      assert(world.sources.delete(citekey = delta, mode = Deletion.Mode.Apply, creator = manual).isLeft)
      assert(world.sources.get(delta).isRight)
      assertEquals(loaded(world, walls.slug), walled)
      assertEquals(critiques(world), Vector(alpha -> delta))
    }

object SourceReferralContract:
  enum Refusal derives CanEqual:
    case None, AfterResearch

  final case class World(sources: SourceService, articles: ArticleService)

  final case class Sample(slug: Slug, asked: Article.Put.Asked)

  def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  def alpha: Citekey = Citekey("zqalpha1990_walls")
  def moved: Citekey = Citekey("zqalpha1991_walls")
  def beta: Citekey = Citekey("zqbeta2001_harbour")
  def eps: Citekey = Citekey("zqeps1999_lost")
  def delta: Citekey = Citekey("zqdelta2010_gone")

  def original: Article.Body = Article.Body(
    "The walls [[zqalpha1990_walls]]; see [[zqalpha1990|the walls]] and [[ zqalpha1990_walls #Gate ]], " +
      "![[zqalpha1990_walls]] and the harbour [[zqbeta2001_harbour]].\n"
  )

  def renamed: Article.Body = Article.Body(
    "The walls [[zqalpha1991_walls]]; see [[zqalpha1991_walls|the walls]] and [[ zqalpha1991_walls #Gate ]], " +
      "![[zqalpha1990_walls]] and the harbour [[zqbeta2001_harbour]].\n"
  )

  def renamedBack: Article.Body = Article.Body(
    "The walls [[zqalpha1990_walls]]; see [[zqalpha1990_walls|the walls]] and [[ zqalpha1990_walls #Gate ]], " +
      "![[zqalpha1990_walls]] and the harbour [[zqbeta2001_harbour]].\n"
  )

  private def asked(
      title: Article.Title,
      body: Article.Body,
      summary: Option[Article.Summary],
      reasons: Vector[Article.Put.Reason]
  ): Article.Put.Asked =
    Article.Put.Asked(
      title = title,
      kind = Article.Kind.Word("concept"),
      body = body,
      summary = summary,
      tags = Vector.empty,
      regions = Vector.empty,
      start = None,
      end = None,
      filter = None,
      reasons = reasons
    )

  def walls: Sample = Sample(
    Slug("zq_walls"),
    asked(
      title = Article.Title("The walls"),
      body = original,
      summary = Some(Article.Summary("On [[zqalpha1990_walls]].")),
      reasons = Vector(
        Article.Put.Reason(Article.Put.Reason.Name("zqalpha1990_walls"), Article.Rationale("The source.")),
        Article.Put.Reason(Article.Put.Reason.Name("zqdelta2010_gone"), Article.Rationale("Lost."))
      )
    )
  )

  def other: Sample = Sample(
    Slug("zq_other"),
    asked(
      title = Article.Title("The harbour"),
      body = Article.Body("The harbour [[zqbeta2001_harbour]].\n"),
      summary = None,
      reasons = Vector.empty
    )
  )

  def lost: Sample = Sample(
    Slug("zq_lost"),
    asked(
      title = Article.Title("A lost report"),
      body = Article.Body("Reported in [[zqeps1999]].\n"),
      summary = None,
      reasons = Vector.empty
    )
  )

  final class Refusing extends Source.Referrer.Held:
    def saved: Source.Referrer.Saved = Unchanged()

    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] = Left(NonEmptyVector.one(Source.Problem.Missing(rename.from)))

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] = Right(Deletion.Report.none)

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      Left(NonEmptyVector.one(Source.Problem.Missing(source.citekey)))

    def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      Left(NonEmptyVector.one(Source.Problem.Missing(deletion.source.citekey)))

  final class Unchanged extends Source.Referrer.Saved:
    def restore(): Unit = ()

  def written: Put = Put(
    title = Source.Title("A source"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = None,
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
