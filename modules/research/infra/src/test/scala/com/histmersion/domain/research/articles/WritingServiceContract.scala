package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.formatting.Format
import domain.library.search.Search
import util.identity.{Ids, Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

abstract class WritingServiceContract extends FunSuite:
  import CoverageWorld.walls
  import WritingServiceContract.*

  protected def withServices[A](research: ResearchState)(use: (ArticleService, WritingService.Site) => A): A

  protected def writing(site: WritingService.Site): WritingService

  protected def site(articles: ArticleService): WritingService.Site =
    val sources = CoverageWorld.coverageSite(articles, Search.Selection.Most(1000), renamed).sources
    WritingService.Site(
      articles = articles,
      sources = sources,
      formatting = FormattingService(
        FormattingService.Site(articles, sources, FormattingServiceContract.plain, putAt)
      ),
      reasons = Article.Rationale.Chars(40),
      ids = ids,
      origin = origin,
      clock = putAt
    )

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
      versions = Vector.empty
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
        versions = articles.versions(walls.slug),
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
      assertEquals(articles.versions(Slug("zr_new")), Right(Vector.empty))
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
      assertEquals(articles.versions(walls.slug).map(_.size), Right(1))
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
        assertEquals(articles.versions(walls.slug), Right(Vector.empty), problem.toString)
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

object WritingServiceContract:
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
