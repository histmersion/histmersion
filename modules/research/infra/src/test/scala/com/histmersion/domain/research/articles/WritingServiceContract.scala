package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.formatting.Format
import domain.library.search.Search
import domain.research.articles.stored.Yaml
import util.database.TestDatabase
import util.identity.{Ids, Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean

abstract class WritingServiceContract extends FunSuite:
  import CoverageWorld.walls
  import WritingServiceContract.*

  protected def withServices[A](research: ResearchState)(use: (ArticleService, WritingService.Site) => A): A

  protected def writing(site: WritingService.Site): WritingService

  test("article creation refreshes restored origin without changing earlier articles"):
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    withServices(ResearchState.empty) { (articles, made) =>
      val service = writing(made)
      val first = service
        .put(Slug("zr_before"), fresh, WritingService.Gate.Lenient, manual)
        .fold(problems => fail(problems.toString), identity)
      val restored = Id.v7[Origin](Instant.EPOCH, Id.Random(high = 19L, low = 20L))
      assertEquals(TestDatabase.quiet(service.restored(restored)), Right(()))
      assertEquals(
        service.put(Slug("zr_after"), fresh, WritingService.Gate.Lenient, manual).map(_.origin),
        Right(restored)
      )
      assertEquals(articles.load(first.slug), Right(Some(first)))
    }

  test("export then parse then put preserves the article and atomically saves its replaced version on both twins"):
    withServices(ResearchState.empty) { (articles, made) =>
      val first = written(made, Slug("zr_roundtrip"), fresh, WritingService.Gate.Lenient).getOrElse(fail("first put"))
      val parsed = Yaml()
        .read(Yaml().written(Article.Note(first, None)), Slug.Asked("fallback"), Article.Kind.Word("myth"))
        .getOrElse(fail("invalid note"))
        .getOrElse(fail("parse"))
      assertEquals(Slug.parsed(parsed.slug).toOption, Some(first.slug))
      val imported = written(made, first.slug, parsed.put, WritingService.Gate.Lenient).getOrElse(fail("second put"))
      assertEquals(imported.modify(_.updated).setTo(first.updated), first)
      assertEquals(history(articles, first.slug).map(_.map(_.body)), Right(Vector(first.body)))
      assertEquals(history(articles, first.slug).map(_.map(_.summary)), Right(Vector(first.summary)))
      assertEquals(articles.load(first.slug), Right(Some(imported)))
    }

  protected def site(articles: ArticleService): WritingService.Site = WritingServiceContract.over(articles)

  private def written(
      made: WritingService.Site,
      slug: Slug,
      asked: Article.Put.Asked,
      gate: WritingService.Gate
  ): Either[Problems, Article] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    writing(made).put(slug, asked, gate, manual)

  private def stored: ResearchState =
    ResearchState(
      articles = Map(walls.slug -> walls),
      aliases = Map(Slug("zr_old") -> walls.slug),
      links = Set(Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("zrbeta2001_harbour"))),
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )

  final private case class Outcome(
      written: Either[Problems, Article],
      loaded: Either[Problems, Option[Article]],
      versions: Either[Problems, Vector[Article.Version]],
      cites: Either[Problems, Vector[Article.Target]]
  )

  private def put(asked: Article.Put.Asked, gate: WritingService.Gate = WritingService.Gate.Lenient): Outcome =
    withServices(stored) { (articles, made) =>
      Outcome(
        written = written(made, walls.slug, asked, gate),
        loaded = articles.load(walls.slug),
        versions = history(articles, walls.slug),
        cites = articles.cites(walls.slug)
      )
    }

  test("a put creates the article whole: trimmed, the lede as summary, generated sections dropped, links derived"):
    withServices(stored) { (articles, made) =>
      val created = written(made, Slug("zr_new"), fresh, WritingService.Gate.Lenient)
      val expected = Article(
        slug = Slug("zr_new"),
        uid = firstUid,
        title = Article.Title("The new article"),
        kind = Article.Kind.Myth,
        body = Article.Body(
          "# The new article\n\nThe walls rose [[zralpha1990_walls]], as [[zr_walls]] says.\n\n" +
            "## After\n\nKept [[zrold1980_kings]]."
        ),
        summary = Some(Article.Summary("The walls rose [[zralpha1990_walls]], as [[zr_walls]] says.")),
        tags = Vector(Article.Tag("zr-art"), Article.Tag("walls")),
        regions = Vector(Article.Region("Zrland")),
        period = Period.from(Year(-1600L), Year(-1400L)).toOption,
        filter = Some(
          CoverageWorld.filter
            .modify(_.tags)
            .setTo(Vector(Article.Tag("zr-oracle"), Article.Tag("zr-art")))
            .modify(_.extraQueries)
            .setTo(Vector.empty)
        ),
        reasons = Map(
          Article.Target("zrdelta2010_survey") -> Article.Rationale("Region-wide; no walls."),
          Article.Target("zrgamma1975_kings") -> Article.Rationale("Renamed since.")
        ),
        creator = manual,
        origin = origin,
        created = Some(Article.Time.of(putAt)),
        updated = Article.Time.of(putAt)
      )
      assertEquals(created, Right(expected))
      assertEquals(articles.load(Slug("zr_new")), Right(Some(expected)))
      assertEquals(history(articles, Slug("zr_new")), Right(Vector.empty))
      assertEquals(
        articles.cites(Slug("zr_new")),
        Right(Vector(Article.Target("zralpha1990_walls"), Article.Target("zrgamma1975_kings")))
      )
      assertEquals(
        articles.backlinks(Article.Target("zr_walls"), Article.Link.Kind.Article).map(_.map(_.slug)),
        Right(Vector(Slug("zr_new")))
      )
    }

  test("replacing keeps the uid, origin, creator and creation, saves the replaced text as a version, relinks"):
    val done = put(fresh)
    assertEquals(
      done.written.map(article => (article.uid, article.origin, article.creator, article.created)),
      Right((walls.uid, walls.origin, walls.creator, walls.created))
    )
    assertEquals(done.loaded.map(_.map(_.title)), Right(Some(Article.Title("The new article"))))
    assertEquals(done.loaded.map(_.map(_.updated)), Right(Some(Article.Time.of(putAt))))
    assertEquals(
      done.versions,
      Right(
        Vector(
          Article.Version(
            slug = walls.slug,
            body = walls.body,
            summary = walls.summary,
            updated = walls.updated,
            creator = manual,
            replaced = Article.Time.of(putAt)
          )
        )
      )
    )
    assertEquals(
      done.cites,
      Right(Vector(Article.Target("zralpha1990_walls"), Article.Target("zrgamma1975_kings")))
    )

  test("an old slug writes the article it was renamed to"):
    withServices(stored) { (articles, made) =>
      val renamedTo = written(made, Slug("zr_old"), fresh, WritingService.Gate.Lenient)
      assertEquals(renamedTo.map(_.slug), Right(walls.slug))
      assertEquals(articles.load(Slug("zr_old")), Right(None))
      assertEquals(history(articles, walls.slug).map(_.size), Right(1))
    }

  test("strict refuses a formatting error and writes nothing; lenient writes it with the error"):
    val broken = fresh.modify(_.summary).setTo(Some(Article.Summary("Broken [[zr_walls] link.")))
    val refused = put(broken, WritingService.Gate.Strict)
    assertEquals(
      refused.written.left.map(_.toVector.collect { case Format.Refused(errors) => errors.toVector.map(_.field) }),
      Left(Vector(Vector(Format.Field.Summary)))
    )
    assertEquals(refused.loaded, Right(Some(walls)))
    assertEquals(refused.versions, Right(Vector.empty))
    assertEquals(put(broken).written.map(_.summary), Right(Some(Article.Summary("Broken [[zr_walls] link."))))

  test("each refused put names its problem and writes nothing"):
    val refusals: Vector[(Article.Put.Asked, Problem)] = Vector(
      fresh.modify(_.title).setTo(Article.Title("  ")) -> Article.Problem.Untitled,
      fresh.modify(_.kind).setTo(Article.Kind.Word("Not A Kind!")) ->
        Article.Problem.Unkind(Article.Kind.Word("Not A Kind!")),
      fresh.modify(_.end).setTo(None) -> Article.Problem.HalfPeriod,
      fresh.modify(_.start).setTo(Some(Year(-1300L))) ->
        Period.Problem.EndsBeforeStart(start = Year(-1300L), end = Year(-1400L)),
      fresh.modify(_.summary).setTo(Some(Article.Summary("TODO"))) -> Article.Problem.StandIn(Article.Summary("TODO")),
      fresh.modify(_.reasons).setTo(Vector(reason(Article.Put.Reason.Name("Not a key!"), Article.Rationale("why")))) ->
        Article.Problem.Unnamed(Article.Put.Reason.Name("Not a key!")),
      fresh.modify(_.reasons).setTo(Vector(reason(Article.Put.Reason.Name("zralpha1990_walls"), overlong))) ->
        Article.Problem.Overlong(
          Citekey("zralpha1990_walls"),
          length = Article.Rationale.Chars(41),
          most = Article.Rationale.Chars(40)
        ),
      fresh
        .modify(_.filter)
        .setTo(Some(filtered.modify(_.status).setTo(Vector(Article.Filter.Status("Current, bogus"))))) ->
        Article.Problem.UnknownStatus(NonEmptyVector.one(Article.Filter.Status("bogus"))),
      fresh
        .modify(_.filter)
        .setTo(Some(filtered.modify(_.from).setTo(Some(Year(-1000L))).modify(_.to).setTo(Some(Year(-2000L))))) ->
        Article.Problem.Inverted(Year(-1000L), Year(-2000L)),
      fresh.modify(_.filter).setTo(Some(CoverageWorld.filter.modify(_.tags).setTo(Vector.empty))) ->
        Article.Problem.Unanchored
    )
    withServices(stored) { (articles, made) =>
      refusals.foreach { (asked, problem) =>
        val refused = written(made, walls.slug, asked, WritingService.Gate.Lenient)
        assertEquals(refused.left.map(_.toVector), Left(Vector(problem)), problem.toString)
        assertEquals(articles.load(walls.slug), Right(Some(walls)), problem.toString)
        assertEquals(history(articles, walls.slug), Right(Vector.empty), problem.toString)
      }
    }

  test("an empty filter records none; an empty reason removes it, the last reason for a citekey wins"):
    val asked = fresh
      .modify(_.filter)
      .setTo(Some(filtered.modify(_.tags).setTo(Vector(Article.Tag(" , ")))))
      .modify(_.reasons)
      .setTo(
        Vector(
          reason(Article.Put.Reason.Name("[[ZRDELTA2010_SURVEY]]"), Article.Rationale("first")),
          reason(Article.Put.Reason.Name("zrdelta2010_survey"), Article.Rationale("  Region-wide.  ")),
          reason(Article.Put.Reason.Name("zrbeta2001_harbour"), Article.Rationale("dropped")),
          reason(Article.Put.Reason.Name("zrbeta2001_harbour"), Article.Rationale(" "))
        )
      )
    val done = put(asked)
    assertEquals(done.written.map(_.filter), Right(None))
    assertEquals(
      done.written.map(_.reasons),
      Right(Map(Article.Target("zrdelta2010_survey") -> Article.Rationale("Region-wide.")))
    )

  private def patched(
      made: WritingService.Site,
      slug: Slug,
      asked: Article.Patch.Asked,
      gate: WritingService.Gate = WritingService.Gate.Lenient
  ): Either[Problems, Article] =
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    writing(made).patch(slug, asked, gate, manual)

  private def critique(src: Critique.Name, dst: Critique.Name, text: Article.Rationale): Critique.Asked =
    Critique.Asked(src = src, dst = dst, text = text, by = None)

  private def unchanged(articles: ArticleService, clue: String): Unit =
    assertEquals(articles.load(walls.slug), Right(Some(walls)), clue)
    assertEquals(history(articles, walls.slug), Right(Vector.empty), clue)
    assertEquals(articles.critiques(walls.slug), Right(Vector.empty), clue)

  test("a patch changes only the named parts, keeps the replaced text as a version and derives the links again"):
    withServices(stored) { (articles, made) =>
      val asked = untouched
        .modify(_.title)
        .setTo(Some(Article.Title(" Walls ")))
        .modify(_.append)
        .setTo(Some(Article.Body("Gates [[zrold1980_kings]].")))
        .modify(_.section)
        .setTo(Some(Article.Patch.Section("not used")))
        .modify(_.reasons)
        .setTo(Vector(reason(Article.Put.Reason.Name("zrold1980_kings"), Article.Rationale("Renamed."))))
      val done = patched(made, Slug("zr_old"), asked)
      val body = Article.Body(
        "Walls [[zralpha1990_walls]] were challenged [[zrbeta2001_harbour]].\n\nKings [[zrgamma1975_kings]].\n\n" +
          "Outside [[zreps2020]].\n\n## Not used\n\n- [[zrdelta2010_survey]] — written by hand\n\nGates [[zrold1980_kings]]."
      )
      val expected = walls
        .modify(_.title)
        .setTo(Article.Title("Walls"))
        .modify(_.body)
        .setTo(body)
        .modify(_.reasons)
        .setTo(walls.reasons.updated(Article.Target("zrgamma1975_kings"), Article.Rationale("Renamed.")))
        .modify(_.updated)
        .setTo(Article.Time.of(putAt))
      assertEquals(done, Right(expected))
      assertEquals(articles.load(walls.slug), Right(Some(expected)))
      assertEquals(
        history(articles, walls.slug),
        Right(
          Vector(
            Article.Version(
              slug = walls.slug,
              body = walls.body,
              summary = walls.summary,
              updated = walls.updated,
              creator = manual,
              replaced = Article.Time.of(putAt)
            )
          )
        )
      )
      assertEquals(
        articles.cites(walls.slug),
        Right(
          Vector(
            Article.Target("zralpha1990_walls"),
            Article.Target("zrbeta2001_harbour"),
            Article.Target("zrdelta2010_survey"),
            Article.Target("zrgamma1975_kings")
          )
        )
      )
    }

  test("a patch of critique reasons alone keeps the article, its versions and its time; an empty reason clears"):
    withServices(stored) { (articles, made) =>
      val stated = untouched
        .modify(_.critiques)
        .setTo(
          Vector(
            critique(
              Critique.Name("ZRBETA2001_HARBOUR"),
              Critique.Name("zrold1980_kings"),
              Article.Rationale(" About\n trade. ")
            )
          )
        )
        .modify(_.expected)
        .setTo(Some(walls.updated))
      assertEquals(patched(made, walls.slug, stated), Right(walls))
      assertEquals(articles.load(walls.slug), Right(Some(walls)))
      assertEquals(history(articles, walls.slug), Right(Vector.empty))
      assertEquals(
        articles.critiques(walls.slug),
        Right(
          Vector(
            Critique.Reason(
              slug = walls.slug,
              src = Citekey("zrgamma1975_kings"),
              dst = Citekey("zrbeta2001_harbour"),
              text = Article.Rationale("About trade."),
              by = Critique.Setter.person
            )
          )
        )
      )
      val cleared = untouched
        .modify(_.critiques)
        .setTo(
          Vector(
            critique(Critique.Name("zrgamma1975_kings"), Critique.Name("zrbeta2001_harbour"), Article.Rationale(""))
          )
        )
      assertEquals(patched(made, walls.slug, cleared), Right(walls))
      assertEquals(articles.critiques(walls.slug), Right(Vector.empty))
    }

  test("each refused patch names its problem and writes nothing: article, version, links and reasons"):
    val older = Article.Time.of(Clock.fixed(Instant.parse("2000-01-01T00:00:00Z"), ZoneOffset.UTC))
    val unknown =
      critique(Critique.Name("zrnone2000_x"), Critique.Name("zrbeta2001_harbour"), Article.Rationale("x"))
    val undisputed =
      critique(Critique.Name("zralpha1990_walls"), Critique.Name("zrdelta2010_survey"), Article.Rationale("x"))
    val retitled = untouched.modify(_.title).setTo(Some(Article.Title("Changed")))
    val sectioned = retitled
      .modify(_.append)
      .setTo(Some(Article.Body("x")))
      .modify(_.section)
      .setTo(Some(Article.Patch.Section("No such")))
    val refusals: Vector[(Slug, Article.Patch.Asked, Problem)] = Vector(
      (walls.slug, retitled.modify(_.expected).setTo(Some(older)), Article.Problem.Stale(walls.slug, older)),
      (walls.slug, sectioned, Article.Problem.Sectionless(Article.Patch.Section("No such"))),
      (Slug("zr_nothing"), retitled, Article.Problem.Missing(Slug("zr_nothing"))),
      (
        walls.slug,
        retitled.modify(_.kind).setTo(Some(Article.Kind.Word("Not A Kind!"))),
        Article.Problem.Unkind(Article.Kind.Word("Not A Kind!"))
      ),
      (
        walls.slug,
        retitled.modify(_.critiques).setTo(Vector(unknown)),
        Article.Problem.Unsourced(Critique.Name("zrnone2000_x"))
      ),
      (
        walls.slug,
        retitled.modify(_.critiques).setTo(Vector(undisputed)),
        Article.Problem.Undisputed(one = Citekey("zralpha1990_walls"), other = Citekey("zrdelta2010_survey"))
      )
    )
    withServices(stored) { (articles, made) =>
      refusals.foreach { (slug, asked, problem) =>
        assertEquals(patched(made, slug, asked).left.map(_.toVector), Left(Vector(problem)), problem.toString)
        unchanged(articles, problem.toString)
      }
      val broken = retitled.modify(_.append).setTo(Some(Article.Body("Broken [[zr_walls] link.")))
      assertEquals(
        patched(made, walls.slug, broken, WritingService.Gate.Strict).left.map(
          _.toVector.collect { case Format.Refused(errors) => errors.toVector.map(_.field) }
        ),
        Left(Vector(Vector(Format.Field.Body)))
      )
      unchanged(articles, "strict")
    }

  test("the current ifUpdatedAt writes; the same token again has moved on"):
    withServices(stored) { (articles, made) =>
      val asked = untouched
        .modify(_.title)
        .setTo(Some(Article.Title("Walls")))
        .modify(_.expected)
        .setTo(
          Some(walls.updated)
        )
      assertEquals(patched(made, walls.slug, asked).map(_.title), Right(Article.Title("Walls")))
      assertEquals(
        patched(made, walls.slug, asked).left.map(_.toVector),
        Left(Vector(Article.Problem.Stale(walls.slug, walls.updated)))
      )
      assertEquals(history(articles, walls.slug).map(_.size), Right(1))
    }

  private def tagged(tag: Article.Tag): Article.Patch.Asked =
    untouched.modify(_.tags).setTo(Some(Article.Patch.Tags(add = Vector(tag), remove = Vector.empty, replace = None)))

  test("a rival write between the read and the write: without a token both land; with one, the later is stale"):
    withServices(stored) { (articles, made) =>
      val rival = () => patched(made, walls.slug, tagged(Article.Tag("rival")))
      val racing = made.modify(_.articles).setTo(Racing(articles, rival))
      assertEquals(
        patched(racing, walls.slug, tagged(Article.Tag("mine"))).map(_.tags),
        Right(Vector(Article.Tag("rival"), Article.Tag("mine")))
      )
      assertEquals(history(articles, walls.slug).map(_.size), Right(2))
    }
    withServices(stored) { (articles, made) =>
      val rival = () => patched(made, walls.slug, tagged(Article.Tag("rival")))
      val racing = made.modify(_.articles).setTo(Racing(articles, rival))
      val tokened = tagged(Article.Tag("mine")).modify(_.expected).setTo(Some(walls.updated))
      assertEquals(
        patched(racing, walls.slug, tokened).left.map(_.toVector),
        Left(Vector(Article.Problem.Stale(walls.slug, walls.updated)))
      )
      assertEquals(articles.load(walls.slug).map(_.map(_.tags)), Right(Some(Vector(Article.Tag("rival")))))
      assertEquals(history(articles, walls.slug).map(_.size), Right(1))
    }

  test("after a rival write the retried patch writes its article and its critique reason together"):
    withServices(stored) { (articles, made) =>
      val rival = () => patched(made, walls.slug, tagged(Article.Tag("rival")))
      val racing = made.modify(_.articles).setTo(Racing(articles, rival))
      val asked = tagged(Article.Tag("mine"))
        .modify(_.critiques)
        .setTo(
          Vector(
            critique(Critique.Name("zrgamma1975_kings"), Critique.Name("zrbeta2001_harbour"), Article.Rationale("x"))
          )
        )
      assertEquals(
        patched(racing, walls.slug, asked).map(_.tags),
        Right(Vector(Article.Tag("rival"), Article.Tag("mine")))
      )
      assertEquals(articles.critiques(walls.slug).map(_.size), Right(1))
      assertEquals(history(articles, walls.slug).map(_.size), Right(2))
    }

  private def newest(articles: ArticleService, most: Article.Version.Most): Vector[Article.Version.Saved] =
    articles.versions(walls.slug, most) match
      case Right(listed)  => listed
      case Left(problems) => fail(problems.toString)

  private def draft(number: Int): Article.Put.Asked =
    val tally = Article.Body.joined(Vector.fill(number + 1)(Article.Body("I")))
    val body = Article.Body.joined(
      Vector(Article.Body("# Walls\n\nDraft "), tally, Article.Body(" [[zralpha1990_walls]].\n"))
    )
    fresh.modify(_.body).setTo(body)

  test("versions list the newest first, at most the number asked; at one time the later id comes first"):
    withServices(stored) { (articles, made) =>
      val puts = Vector.tabulate(22)(draft).map(asked => written(made, walls.slug, asked, WritingService.Gate.Lenient))
      val kept = puts.map(_.getOrElse(fail("put")))
      val bodies = (walls.body +: kept.dropRight(1).map(_.body)).reverse
      val listed = newest(articles, Article.Version.Most(20))
      assertEquals(listed.map(_.version.body), bodies.take(20))
      assertEquals(listed.map(_.version.replaced).distinct, Vector(Article.Time.of(putAt)))
      assertEquals(listed.map(_.id), listed.map(_.id).distinct.sorted.reverse)
      assertEquals(
        articles.versions(walls.slug, Article.Version.Most(30)).map(_.map(_.version.body)),
        Right(bodies)
      )
      assertEquals(articles.versions(walls.slug, Article.Version.Most(0)), Right(Vector.empty))
      assertEquals(articles.versions(Slug("zr_new"), Article.Version.Most(20)), Right(Vector.empty))
    }

  test("a saved version keeps the whole replaced text; another article's id or an unknown one finds none"):
    withServices(stored) { (articles, made) =>
      val put = written(made, walls.slug, fresh, WritingService.Gate.Lenient).getOrElse(fail("put"))
      val rewritten = untouched.modify(_.body).setTo(Some(Article.Body("Walls [[zralpha1990_walls]] again.")))
      assert(patched(made, walls.slug, rewritten).isRight)
      val noted = untouched
        .modify(_.critiques)
        .setTo(
          Vector(
            critique(
              src = Critique.Name("zrgamma1975_kings"),
              dst = Critique.Name("zrbeta2001_harbour"),
              text = Article.Rationale("Trade.")
            )
          )
        )
      assert(patched(made, walls.slug, noted).isRight)
      val listed = newest(articles, Article.Version.Most(20))
      assertEquals(listed.map(_.version.body), Vector(put.body, walls.body))
      assertEquals(listed.map(_.version.summary), Vector(put.summary, walls.summary))
      listed.foreach(saved => assertEquals(articles.version(walls.slug, saved.id), Right(Some(saved))))
      val oldest = listed.lastOption.getOrElse(fail("no version"))
      assertEquals(
        oldest.version,
        Article.Version(
          slug = walls.slug,
          body = walls.body,
          summary = walls.summary,
          updated = walls.updated,
          creator = manual,
          replaced = Article.Time.of(putAt)
        )
      )
      assertEquals(articles.version(Slug("zr_new"), oldest.id), Right(None))
      assertEquals(articles.version(walls.slug, Article.Version.Id(999999L)), Right(None))
    }

object WritingServiceContract:
  final class Racing(articles: ArticleService, rival: () => Either[Problems, Article]) extends Delegating(articles):
    private val raced = AtomicBoolean(false)
    override def patched(patched: Article.Patched, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] =
      if raced.compareAndSet(false, true) then
        val _ = rival()
      articles.patched(patched, creator)

  abstract class Delegating(articles: ArticleService) extends ArticleService:
    def inventory: Either[Problems, ResearchInventory] = articles.inventory
    def load(slug: Slug): Either[Problems, Option[Article]] = articles.load(slug)
    def canonical(slug: Slug): Either[Problems, Slug] = articles.canonical(slug)
    def slugs: Either[Problems, Vector[Slug]] = articles.slugs
    def every: Either[Problems, Vector[Article]] = articles.every
    def refs(slugs: Set[Slug]): Either[Problems, Vector[Article.Ref]] = articles.refs(slugs)
    def backlinks(target: Article.Target, kind: Article.Link.Kind): Either[Problems, Vector[Article.Backlink]] =
      articles.backlinks(target, kind)
    def cites(slug: Slug): Either[Problems, Vector[Article.Target]] = articles.cites(slug)
    def cited: Either[Problems, Vector[Citekey]] = articles.cited
    def listed(query: Listing.Query): Either[Problems, Listing] = articles.listed(query)
    def critiques(slug: Slug): Either[Problems, Vector[Critique.Reason]] = articles.critiques(slug)
    def known(slugs: Set[Slug], uids: Set[Id[Record]]): Either[Problems, Article.Known] = articles.known(slugs, uids)
    def unread(read: Article.Read, page: Paging): Either[Problems, Paging.Paged[Article.Entry]] =
      articles.unread(read, page)
    def versions(slug: Slug, most: Article.Version.Most): Either[Problems, Vector[Article.Version.Saved]] =
      articles.versions(slug, most)
    def version(slug: Slug, id: Article.Version.Id): Either[Problems, Option[Article.Version.Saved]] =
      articles.version(slug, id)
    def rewritten(rewrite: Article.Rewrite, creator: Creator)(using
        Granted.ResearchRepair
    ): Either[Problems, Article] = articles.rewritten(rewrite, creator)
    def written(write: Article.Written, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Article] =
      articles.written(write, creator)
    def patched(patched: Article.Patched, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = articles.patched(patched, creator)
    def mentioning(slug: Slug): Either[Problems, Vector[Article]] = articles.mentioning(slug)
    def renamed(planned: Article.Rename.Planned, creator: Creator, follower: Article.Rename.Follower)(using
        Granted.ResearchWrite
    ): Either[Problems, Article.Rename.Done] = articles.renamed(planned, creator, follower)
    def deleted(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Article] = articles.deleted(slug)

  def over(articles: ArticleService): WritingService.Site =
    val world = CoverageWorld.coverageSite(articles, Search.Selection.Most(1000), renamed)
    val sources = world.sources
    WritingService.Site(
      articles = articles,
      sources = sources,
      citations = world.citations,
      formatting = FormattingService(
        FormattingService.Site(articles, sources, FormattingServiceContract.plain, putAt)
      ),
      reasons = Article.Rationale.Chars(40),
      ids = ids,
      origin = origin,
      clock = putAt
    )

  def history(articles: ArticleService, slug: Slug): Either[Problems, Vector[Article.Version]] =
    articles.versions(slug, Article.Version.Most(100)).map(_.map(_.version))

  def untouched: Article.Patch.Asked = Article.Patch.Asked(
    title = None,
    summary = None,
    body = None,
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

  def putAt: Clock = Clock.fixed(Instant.parse("2026-12-09T11:00:00.246813Z"), ZoneOffset.UTC)

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-09T08:00:00Z"), Id.Random(high = 6L, low = 6L))

  def ids: IdSource = Ids(putAt, Random(41))

  def firstUid: Id[Record] = Ids(putAt, Random(41)).next[Record]()

  def renamed: Map[Citekey, Citekey] = Map(Citekey("zrold1980_kings") -> Citekey("zrgamma1975_kings"))

  def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  def overlong: Article.Rationale = Article.Rationale("wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww")

  def reason(name: Article.Put.Reason.Name, text: Article.Rationale): Article.Put.Reason =
    Article.Put.Reason(name = name, text = text)

  def filtered: Article.Filter = CoverageWorld.filter.modify(_.extraQueries).setTo(Vector.empty)

  def fresh: Article.Put.Asked = Article.Put.Asked(
    title = Article.Title("  The new article "),
    kind = Article.Kind.Word(" Myth"),
    body = Article.Body(
      "# The new article\n\nThe walls rose [[zralpha1990_walls]], as [[zr_walls]] says.\n\n" +
        "<!-- generated from the article's filter: edits here are not kept -->\n\n## Not used\n\n- generated\n\n" +
        "<!-- end of generated sections -->\n\n## After\n\nKept [[zrold1980_kings]].\n"
    ),
    summary = Some(Article.Summary("   ")),
    tags = Vector(Article.Tag(" zr-art"), Article.Tag("walls"), Article.Tag("zr-art"), Article.Tag("")),
    regions = Vector(Article.Region("Zrland ")),
    start = Some(Year(-1600L)),
    end = Some(Year(-1400L)),
    filter = Some(filtered.modify(_.tags).setTo(Vector(Article.Tag("zr-oracle, zr-art")))),
    reasons = Vector(
      reason(Article.Put.Reason.Name("zrdelta2010_survey"), Article.Rationale("Region-wide;\n  no walls.")),
      reason(Article.Put.Reason.Name("[[ZROLD1980_KINGS]]"), Article.Rationale("Renamed since."))
    )
  )
