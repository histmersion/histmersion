package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.research.articles.review.{Ledger, LedgerService, ReviewWorld}
import util.identity.{Ids, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean

abstract class RenamingServiceContract extends FunSuite:
  import CoverageWorld.walls
  import RenamingServiceContract.*
  import WritingServiceContract.{history, manual, untouched}

  protected def withServices[A](research: ResearchState)(use: Services => A): A

  private def renamed(services: Services, slug: Slug, to: Slug): Either[Problems, Article.Rename.Done] =
    over(services, services.site, slug = slug, to = to)

  private def over(
      services: Services,
      site: WritingService.Site,
      slug: Slug,
      to: Slug
  ): Either[Problems, Article.Rename.Done] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    services.writing(site).rename(slug = slug, to = to, manual)

  private def deleted(services: Services, slug: Slug): Either[Problems, Slug] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    services.writing(services.site).delete(slug)

  private def patched(services: Services, slug: Slug, asked: Article.Patch.Asked): Either[Problems, Article] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    services.writing(services.site).patch(slug, asked, WritingService.Gate.Lenient, manual)

  private def planned(services: Services, planned: Article.Rename.Planned): Either[Problems, Article.Rename.Done] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    services.articles.renamed(planned, manual, Article.Rename.Follower.none)

  private def loaded(services: Services, slug: Slug): Option[Article] =
    services.articles.load(slug) match
      case Right(found)   => found
      case Left(problems) => fail(problems.toString)

  private def listed(services: Services, slug: Slug): Vector[Article.Version.Saved] =
    services.articles.versions(slug, Article.Version.Most(10)) match
      case Right(found)   => found
      case Left(problems) => fail(problems.toString)

  private def retitled(services: Services): Article =
    patched(services, walls.slug, untouched.modify(_.title).setTo(Some(Article.Title("Walls")))) match
      case Right(found)   => found
      case Left(problems) => fail(problems.toString)

  test("a rename by an old slug moves the article, its versions, links, reasons and old slugs; links follow"):
    withServices(stored) { services =>
      val patched = retitled(services)
      val cited = services.articles.cites(walls.slug)
      assertEquals(
        renamed(services, slug = Slug("zr_old"), to = Slug("zr_city_walls")),
        Right(
          Article.Rename.Done(
            from = walls.slug,
            to = Slug("zr_city_walls"),
            rewritten = Vector(harbour.slug, index.slug)
          )
        )
      )
      val articles = services.articles
      assertEquals(loaded(services, walls.slug), None)
      assertEquals(loaded(services, Slug("zr_city_walls")), Some(patched.modify(_.slug).setTo(Slug("zr_city_walls"))))
      assertEquals(articles.canonical(walls.slug), Right(Slug("zr_city_walls")))
      assertEquals(articles.canonical(Slug("zr_old")), Right(Slug("zr_city_walls")))
      assertEquals(
        articles.known(Set(walls.slug, Slug("zr_old")), Set.empty).map(_.aliases),
        Right(Map(walls.slug -> Slug("zr_city_walls"), Slug("zr_old") -> Slug("zr_city_walls")))
      )
      assertEquals(history(articles, walls.slug), Right(Vector.empty))
      assertEquals(
        history(articles, Slug("zr_city_walls")).map(_.map(version => (version.slug, version.body))),
        Right(Vector(Slug("zr_city_walls") -> walls.body))
      )
      assertEquals(articles.critiques(walls.slug), Right(Vector.empty))
      assertEquals(
        articles.critiques(Slug("zr_city_walls")),
        Right(Vector(CoverageWorld.reason.modify(_.slug).setTo(Slug("zr_city_walls"))))
      )
      assertEquals(
        loaded(services, harbour.slug).map(article => (article.body, article.summary)),
        Some(
          (
            Article.Body(
              "A hero [[zrbeta2001_harbour]]. See [[zr_city_walls|the walls]] and [[ zr_city_walls #gate]]."
            ),
            Some(Article.Summary("The myth of [[zr_city_walls]]."))
          )
        )
      )
      assertEquals(
        history(articles, harbour.slug).map(_.map(version => (version.body, version.summary, version.updated))),
        Right(Vector((harbour.body, harbour.summary, harbour.updated)))
      )
      assertEquals(
        loaded(services, index.slug).map(_.body),
        Some(Article.Body("- [[zr_city_walls]]\n- [[zr_missing]]\n- ![[zr_walls]]\n- \\[\\[zr_city_walls\\]\\]"))
      )
      assertEquals(loaded(services, plain.slug), Some(plain))
      assertEquals(history(articles, plain.slug), Right(Vector.empty))
      assertEquals(
        articles.backlinks(Article.Target("zr_city_walls"), Article.Link.Kind.Article).map(_.map(_.slug)),
        Right(Vector(harbour.slug, index.slug))
      )
      assertEquals(articles.backlinks(Article.Target("zr_walls"), Article.Link.Kind.Article), Right(Vector.empty))
      assertEquals(articles.cites(Slug("zr_city_walls")), cited)
      assertEquals(articles.cites(walls.slug), Right(Vector.empty))
    }

  test("each refused rename names its problem and changes nothing"):
    val refusals: Vector[(Slug, Slug, Problem)] = Vector(
      (walls.slug, harbour.slug, Article.Problem.Taken(harbour.slug)),
      (walls.slug, walls.slug, Article.Problem.Taken(walls.slug)),
      (Slug("zr_old"), walls.slug, Article.Problem.Taken(walls.slug)),
      (walls.slug, Slug("zr_former"), Article.Problem.Aliased(slug = Slug("zr_former"), other = harbour.slug)),
      (Slug("zr_nothing"), Slug("zr_other"), Article.Problem.Missing(Slug("zr_nothing")))
    )
    withServices(stored) { services =>
      val before = snapshot(services)
      refusals.foreach { (slug, to, problem) =>
        assertEquals(
          renamed(services, slug = slug, to = to).left.map(_.toVector),
          Left(Vector(problem)),
          problem.toString
        )
        assertEquals(snapshot(services), before, problem.toString)
      }
    }

  test("a stale planned rewrite refuses the whole rename: no slug, alias, link or version moves"):
    withServices(stored) { services =>
      val before = snapshot(services)
      val rename = Article.Rename.of(from = walls.slug, to = Slug("zr_city_walls")).getOrElse(fail("rename"))
      val texts = Vector(harbour, index).map(article => article -> rename.retexted(article).getOrElse(fail("text")))
      val later = Article.Time.of(WritingServiceContract.putAt)
      val plan = Article.Rename.Planned(
        rename = rename,
        mentioning = Set(harbour.slug, index.slug, plain.slug),
        retexts = texts.map((article, text) =>
          Article.Rename.Retext(
            slug = article.slug,
            text = text,
            links = Set.empty,
            expected = if article.slug == index.slug then later else article.updated,
            at = later
          )
        ),
        expected = walls.updated
      )
      assertEquals(
        planned(services, plan).left.map(_.toVector),
        Left(Vector(Article.Problem.Stale(index.slug, later)))
      )
      assertEquals(snapshot(services), before)
      val unplanned = plan.modify(_.mentioning).setTo(Set(walls.slug))
      assertEquals(
        planned(services, unplanned).left.map(_.toVector),
        Left(Vector(Article.Problem.Stale(walls.slug, walls.updated)))
      )
      assertEquals(snapshot(services), before)
    }

  test("a rename back to its own old slug drops that alias; a chain of renames keeps every old slug resolving"):
    withServices(stored) { services =>
      assertEquals(renamed(services, slug = walls.slug, to = Slug("zr_old")).map(_.to), Right(Slug("zr_old")))
      assertEquals(services.articles.canonical(walls.slug), Right(Slug("zr_old")))
      assertEquals(services.articles.canonical(Slug("zr_old")), Right(Slug("zr_old")))
      assertEquals(
        services.articles.known(Set(walls.slug, Slug("zr_old")), Set.empty).map(_.aliases),
        Right(Map(walls.slug -> Slug("zr_old")))
      )
      assertEquals(renamed(services, slug = walls.slug, to = Slug("zr_third")).map(_.from), Right(Slug("zr_old")))
      Vector(walls.slug, Slug("zr_old"), Slug("zr_third")).foreach { slug =>
        assertEquals(services.articles.canonical(slug), Right(Slug("zr_third")), slug.toString)
      }
      assertEquals(loaded(services, Slug("zr_third")).map(_.uid), Some(walls.uid))
      assertEquals(
        loaded(services, harbour.slug).map(_.summary),
        Some(Some(Article.Summary("The myth of [[zr_third]].")))
      )
      assertEquals(history(services.articles, harbour.slug).map(_.size), Right(2))
    }

  test("a rival write between the plan and the rename: the rename is planned again and rewrites the rival's text"):
    withServices(stored) { services =>
      val append = untouched.modify(_.append).setTo(Some(Article.Body("Also [[zr_walls]].")))
      val rival = () => patched(services, harbour.slug, append).map(_ => ())
      val racing = services.site.modify(_.articles).setTo(Racing(services.articles, rival))
      assertEquals(
        over(services, racing, slug = walls.slug, to = Slug("zr_city_walls")).map(_.rewritten),
        Right(Vector(harbour.slug, index.slug))
      )
      assertEquals(
        loaded(services, harbour.slug).map(_.body),
        Some(
          Article.Body(
            "A hero [[zrbeta2001_harbour]]. See [[zr_city_walls|the walls]] and [[ zr_city_walls #gate]].\n\n" +
              "Also [[zr_city_walls]]."
          )
        )
      )
      assertEquals(history(services.articles, harbour.slug).map(_.size), Right(2))
    }

  test("a delete by an old slug removes the article, its versions, links out, old slugs and reasons, tombstoned"):
    withServices(stored) { services =>
      val _ = retitled(services)
      assertEquals(deleted(services, Slug("zr_old")), Right(walls.slug))
      val articles = services.articles
      assertEquals(loaded(services, walls.slug), None)
      assertEquals(history(articles, walls.slug), Right(Vector.empty))
      assertEquals(articles.critiques(walls.slug), Right(Vector.empty))
      assertEquals(articles.cites(walls.slug), Right(Vector.empty))
      assertEquals(articles.canonical(Slug("zr_old")), Right(Slug("zr_old")))
      assertEquals(articles.known(Set(Slug("zr_old")), Set(walls.uid)), Right(Article.Known(Vector.empty, Map.empty)))
      assertEquals(
        articles.known(Set(Slug("zr_former")), Set.empty).map(_.aliases),
        Right(Map(Slug("zr_former") -> harbour.slug))
      )
      assertEquals(loaded(services, harbour.slug), Some(harbour))
      assertEquals(history(articles, harbour.slug), Right(Vector.empty))
      assertEquals(
        articles.backlinks(Article.Target("zr_walls"), Article.Link.Kind.Article).map(_.map(_.slug)),
        Right(Vector(harbour.slug, index.slug))
      )
      assertEquals(
        services.tombstoned(Set(walls.uid, harbour.uid)),
        Right(Set(walls.uid))
      )
      assertEquals(
        deleted(services, walls.slug).left.map(_.toVector),
        Left(Vector(Article.Problem.Missing(walls.slug)))
      )
      assertEquals(
        deleted(services, Slug("zr_nothing")).left.map(_.toVector),
        Left(Vector(Article.Problem.Missing(Slug("zr_nothing"))))
      )
    }

  test("a delete keeps the version ids issued: the next version is numbered after the deleted article's"):
    withServices(stored) { services =>
      val gone = retitled(services)
      val issued = listed(services, walls.slug)
      assertEquals(issued.size, 1)
      assertEquals(deleted(services, gone.slug), Right(walls.slug))
      assert(patched(services, harbour.slug, untouched.modify(_.title).setTo(Some(Article.Title("Harbour")))).isRight)
      val next = listed(services, harbour.slug)
      val ids = summon[Ordering[Article.Version.Id]]
      assertEquals(next.size, 1)
      assert(next.forall(found => issued.forall(old => ids.lt(old.id, found.id))), (issued ++ next).toString)
    }

  test("the review ledger follows a rename, keeping what it stored, and goes with a delete"):
    withServices(stored) { services =>
      val kept = services.ledgers.ledger(walls.slug)
      assertEquals(kept, Right(Some(ledger)))
      val _ = retitled(services)
      assert(renamed(services, slug = walls.slug, to = Slug("zr_city_walls")).isRight)
      assertEquals(services.ledgers.ledger(walls.slug), Right(None))
      assertEquals(services.ledgers.ledger(Slug("zr_city_walls")), kept)
      assertEquals(
        services.ledgers.ledgers(Set(walls.slug, Slug("zr_city_walls"), harbour.slug)).map(_.keySet),
        Right(Set(Slug("zr_city_walls")))
      )
      assertEquals(deleted(services, walls.slug), Right(Slug("zr_city_walls")))
      assertEquals(services.ledgers.ledger(Slug("zr_city_walls")), Right(None))
    }

  private def snapshot(services: Services): Snapshot =
    val articles = services.articles
    val slugs = Vector(walls.slug, harbour.slug, index.slug, plain.slug, Slug("zr_city_walls"), Slug("zr_other"))
    Snapshot(
      articles = slugs.map(slug => slug -> loaded(services, slug)),
      versions = slugs.map(slug => slug -> history(articles, slug)),
      aliases = articles.known(Set(Slug("zr_old"), Slug("zr_former"), walls.slug), Set.empty).map(_.aliases),
      links = slugs.map(slug =>
        slug -> articles.backlinks(Article.Target.lift.carried(slug), Article.Link.Kind.Article).map(_.map(_.slug))
      ),
      critiques = slugs.map(slug => slug -> articles.critiques(slug))
    )

object RenamingServiceContract:
  import CoverageWorld.walls

  final case class Services(
      articles: ArticleService,
      site: WritingService.Site,
      tombstoned: Set[Id[Record]] => Either[Problems, Set[Id[Record]]],
      writing: WritingService.Site => WritingService,
      ledgers: LedgerService
  )

  def ledger: Ledger = ReviewWorld.history.modify(_.slug).setTo(walls.slug)

  final case class Snapshot(
      articles: Vector[(Slug, Option[Article])],
      versions: Vector[(Slug, Either[Problems, Vector[Article.Version]])],
      aliases: Either[Problems, Map[Slug, Slug]],
      links: Vector[(Slug, Either[Problems, Vector[Slug]])],
      critiques: Vector[(Slug, Either[Problems, Vector[Critique.Reason]])]
  )

  final class Racing(articles: ArticleService, rival: () => Either[Problems, Unit])
      extends WritingServiceContract.Delegating(articles):
    private val raced = AtomicBoolean(false)
    override def renamed(planned: Article.Rename.Planned, creator: Creator, follower: Article.Rename.Follower)(using
        Granted.ResearchWrite
    ): Either[Problems, Article.Rename.Done] =
      if raced.compareAndSet(false, true) then
        val _ = rival()
      articles.renamed(planned, creator, follower)

  def harbour: Article = walls
    .modify(_.slug)
    .setTo(Slug("zr_harbour"))
    .modify(_.uid)
    .setTo(uid(7L))
    .modify(_.title)
    .setTo(Article.Title("The harbour myth"))
    .modify(_.body)
    .setTo(Article.Body("A hero [[zrbeta2001_harbour]]. See [[zr_walls|the walls]] and [[ ZR_Walls #gate]]."))
    .modify(_.summary)
    .setTo(Some(Article.Summary("The myth of [[zr_walls]].")))
    .modify(_.filter)
    .setTo(None)
    .modify(_.reasons)
    .setTo(Map.empty)

  def index: Article = harbour
    .modify(_.slug)
    .setTo(Slug("zr_index"))
    .modify(_.uid)
    .setTo(uid(8L))
    .modify(_.title)
    .setTo(Article.Title("Zr index"))
    .modify(_.body)
    .setTo(Article.Body("- [[zr_walls]]\n- [[zr_missing]]\n- ![[zr_walls]]\n- \\[\\[zr_walls\\]\\]"))
    .modify(_.summary)
    .setTo(None)

  def plain: Article = harbour
    .modify(_.slug)
    .setTo(Slug("zr_plain"))
    .modify(_.uid)
    .setTo(uid(9L))
    .modify(_.title)
    .setTo(Article.Title("Plain"))
    .modify(_.body)
    .setTo(Article.Body("Names zr_walls in prose only."))
    .modify(_.summary)
    .setTo(None)

  def stored: ResearchState =
    ResearchState(
      articles = Vector(walls, harbour, index, plain).map(article => article.slug -> article).toMap,
      aliases = Map(Slug("zr_old") -> walls.slug, Slug("zr_former") -> harbour.slug),
      links = Set(
        Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("zralpha1990_walls")),
        Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("zrbeta2001_harbour")),
        Article.Link(harbour.slug, Article.Link.Kind.Source, Article.Target("zrbeta2001_harbour")),
        Article.Link(harbour.slug, Article.Link.Kind.Article, Article.Target("zr_walls")),
        Article.Link(index.slug, Article.Link.Kind.Article, Article.Target("zr_walls")),
        Article.Link(index.slug, Article.Link.Kind.Article, Article.Target("zr_missing"))
      ),
      critiques = Vector(CoverageWorld.reason),
      versions = Vector.empty,
      issued = None,
      ledgers = Map(walls.slug -> ledger)
    )

  private def uid(seed: Long): Id[Record] = Ids(WritingServiceContract.putAt, Random(seed)).next[Record]()
