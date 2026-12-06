package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.{Ids, Origin, Record}
import java.util.SplittableRandom
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant, LocalDate, ZoneOffset}

object Samples:
  object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  object Day extends Newtype[LocalDate, Pure]:
    def of(text: String): T = carry(LocalDate.parse(text))

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))

  def site: SourceService.Site = SourceService.Site(
    clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC),
    passages = Passages.Limits(
      shown = Passages.Count(10),
      maxShown = Passages.Count(50),
      context = Body.Length(600),
      maxContext = Body.Length(3000),
      maxMatches = Passages.Count(10000),
      time = Passages.Millis(2000L)
    ),
    fullText = Body.Length(40),
    chunk = Body.Length(30),
    mentions = ArticleMentions.Known(Map(tell.citekey -> mentions)),
    ids = Ids(Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC), SplittableRandom(7L)),
    origin = origin
  )

  def stored(transactor: Transactor): SourceService =
    SourceService(
      transactor = transactor,
      repository = PostgresSourceRepository(),
      site = site,
      referrers = Source.Referrer.Registry.none
    )

  def mentions: Vector[ArticleMentions.Mention] =
    Vector(
      ArticleMentions.Mention(
        slug = ArticleMentions.Slug("zq_article"),
        title = Some(ArticleMentions.Title("Zq walls"))
      )
    )

  def only(source: Source): LibraryState = LibraryState(
    sources = Map(source.citekey -> source),
    renamed = Map.empty,
    bodies = Map.empty,
    scans = Map.empty,
    edges = Vector.empty,
    unresolved = Vector.empty,
    findings = Vector.empty
  )

  def lateBronze: Option[Period] = Period.from(start = Year(-1450L), end = Year(-1200L)).toOption

  def tell: Source = Source(
    citekey = Citekey("zqalpha1990_tell"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    title = Source.Title("The walls of Zqtell"),
    authors = Vector(Source.Author("Zqauthor, Ann"), Source.Author("Zqwriter, Bo")),
    doi = Some(Source.Doi("10.1234/zq.1990")),
    year = Some(Year(1990L)),
    venue = Some(Source.Venue("Journal of Zq Studies")),
    status = Source.Status.Contested,
    topics = Vector(Source.Topic("bronze age")),
    regions = Vector(Source.Region("Anatolia")),
    tags = Vector(Source.Tag("zq-trade"), Source.Tag("zq-oracle")),
    period = lateBronze,
    citedBy = Some(Source.Count(12)),
    influential = None,
    summary = Some(Source.Summary("Walls and a harbour.")),
    notes = None,
    provenance = Some(Source.Provenance("openalex")),
    calibre = None,
    sha256 = Some(Source.Sha256("ab12")),
    licence = Some(Source.Licence("CC-BY-4.0")),
    added = Source.Added.lift.carried(Day.of("2026-11-30")),
    updated = Source.Time.lift.carried(Moment.at("2026-12-01T10:15:30Z")),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
    origin = origin
  )

  def tellScan: Body.Text = Body.Text("# Zqtell\n\n## The walls\n\nThe walls of Ḫattuša 𐎀.\n")

  def tellBody: Body = Body(
    Vector(
      Body.Chunk(Body.Chunk.Ord(0), Some(Body.Heading("Zqtell > The walls")), Body.Text("The walls of Ḫattuša 𐎀.")),
      Body.Chunk(Body.Chunk.Ord(1), Some(Body.Heading("Zqtell > The harbour")), Body.Text("Tin came by sea.")),
      Body.Chunk(Body.Chunk.Ord(2), Some(Body.Heading("Zqtell > The walls")), Body.Text("They fell twice.")),
      Body.Chunk(Body.Chunk.Ord(3), None, Body.Text("Zqauthor 1950."))
    )
  )

  def cove: Source = Source(
    citekey = Citekey("zqbeta2001_cove"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:03Z"), Id.Random(high = 7L, low = 8L)),
    title = Source.Title("The Harbour at Zqcove"),
    authors = Vector(Source.Author("Zqwriter, Bo")),
    doi = None,
    year = Some(Year(2001L)),
    venue = None,
    status = Source.Status.Current,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = None,
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.lift.carried(Day.of("2026-12-03")),
    updated = Source.Time.lift.carried(Moment.at("2026-12-03T08:00:00Z")),
    creator = Creator.Unknown(job = None),
    origin = origin
  )

  def bare: Source = Source(
    citekey = Citekey("zqnone2000_x"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:02Z"), Id.Random(high = 5L, low = 6L)),
    title = Source.Title("Untitled"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = Source.Status.Unassessed,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = None,
    notes = Some(Source.Notes("check the scan")),
    provenance = None,
    calibre = Some(Source.CalibreId("417")),
    sha256 = None,
    licence = None,
    added = Source.Added.lift.carried(Day.of("2026-12-02")),
    updated = Source.Time.lift.carried(Moment.at("2026-12-02T08:00:00Z")),
    creator = Creator.Unknown(job = None),
    origin = origin
  )
