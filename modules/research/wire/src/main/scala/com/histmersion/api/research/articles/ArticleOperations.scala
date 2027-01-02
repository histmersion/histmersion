package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import api.kernel.time.Year
import api.library.Citekey
import api.library.findings.Finding
import api.library.formatting.{FormatMarkdown, FormatReport}
import api.library.search.Search
import api.research.articles.Article.Import
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query, stringBodyUtf8AnyFormat, Codec, CodecFormat}

sealed trait ArticleOperations[I, O]

object ArticleOperations extends Catalogue[ArticleOperations], Rendered[ArticleOperations]:
  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  private def field(option: String, path: String, encoding: Projection.Encoding): Projection.Field =
    Projection.Field(name(option), path.split('.').toVector.map(name), encoding)

  private def note: Projection.Note = Projection.Note(
    kinds = Vector("concept", "myth", "culture", "region", "timeline", "report", "index").map(name),
    skip = Vector(name("sources")),
    noun = name("article"),
    input = Projection.Note.Input(
      text = name("text"),
      slug = name("slug"),
      kind = name("kind"),
      mtime = name("mtime"),
      force = name("force"),
      strict = name("strict")
    ),
    result = Projection.Note.Result(
      imported = name("imported"),
      skipped = name("skipped"),
      failed = name("failed"),
      slug = Vector(name("slug"))
    )
  )

  override def projection[I, O](declared: ArticleOperations[I, O]): Option[Projection] = declared match
    case PutArticle =>
      Some(
        Projection(
          argument = Some(name("file.md")),
          switches = Vector(name("strict")),
          fields = Vector(field("kind", "kind", Projection.Encoding.Text)),
          files = Some(
            Projection.Files.Import(
              words(ImportArticle),
              note,
              Projection.Mode.Single,
              words(LintArticle),
              Some(Projection.Lookup(words(NotePlacement), Vector.empty, Vector(name("slug"))))
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case ImportArticle =>
      Some(
        Projection(
          argument = Some(name("dir")),
          switches = Vector(name("force")),
          files =
            Some(Projection.Files.Import(words(ImportArticle), note, Projection.Mode.Directory, Vector.empty, None)),
          confirmation = None,
          job = None
        )
      )
    case ExportArticle =>
      Some(
        Projection(
          argument = Some(name("dir")),
          files = Some(
            Projection.Files.Export(
              words(Slugs),
              Projection.Lookup(
                words(GetArticle),
                Vector(Projection.Value(name("brief"), Command.Segment.Text("true"))),
                Vector(name("article"), name("kind"))
              ),
              note
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case PatchArticle =>
      Some(
        Projection(
          baseline = Some(name("patch")),
          switches = Vector(name("strict"), name("clear-filter")),
          fields = Vector(
            field("title", "title", Projection.Encoding.Text),
            field("summary", "summary", Projection.Encoding.Text),
            field("kind", "kind", Projection.Encoding.Text),
            field("body-file", "body", Projection.Encoding.TextFile),
            field("append-file", "append", Projection.Encoding.TextFile),
            field("tags-add", "tags.add", Projection.Encoding.Csv),
            field("tags-remove", "tags.remove", Projection.Encoding.Csv),
            field("tags-replace", "tags.replace", Projection.Encoding.Csv),
            field("regions", "regions", Projection.Encoding.Csv),
            field("period", "period", Projection.Encoding.Span),
            field("if-updated-at", "ifUpdatedAt", Projection.Encoding.Text),
            field("filter-query", "filter.query", Projection.Encoding.Trimmed),
            field("filter-topics", "filter.topics", Projection.Encoding.Csv),
            field("filter-tags", "filter.tags", Projection.Encoding.Csv),
            field("filter-status", "filter.status", Projection.Encoding.Csv),
            field("filter-places", "filter.places", Projection.Encoding.Csv),
            field("filter-period", "filter", Projection.Encoding.Range),
            field("extra-query", "filter.extraQueries", Projection.Encoding.Repeated),
            field("reason", "reasons", Projection.Encoding.Reason),
            field("critique-reason", "critiqueReasons", Projection.Encoding.Pair)
          ),
          groups =
            Vector(Projection.Group(name("tags"), None), Projection.Group(name("filter"), Some(name("clear-filter")))),
          confirmation = None,
          job = None
        )
      )
    case CheckDraft =>
      Some(
        Projection(
          alternatives = Vector(Vector(name("edits-file"), name("body-file"))),
          fields = Vector(
            field("edits-file", "edits", Projection.Encoding.JsonArrayFile),
            field("body-file", "body", Projection.Encoding.BodyFile),
            field("kind", "kind", Projection.Encoding.Text)
          ),
          confirmation = None,
          job = None
        )
      )
    case Slugs | SourceArticles | ListArticles | GetArticle | CoverageOf | LintArticle | FixArticleFormat |
        ArticleVersions | ArticleVersion | RenameArticle | DeleteArticle | ArticleReview | NotePlacement | LintText =>
      None

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[ArticleOperations] def of(text: String): ProjectionText = carry(text)

  case object Slugs extends ArticleOperations[Unit, Vector[Slug]] with Requires[Permission.ResearchRead]
  case object SourceArticles extends ArticleOperations[Citekey, Vector[Backlink]] with Requires[Permission.ResearchRead]
  case object ListArticles extends ArticleOperations[Listing.Asked, Listing] with Requires[Permission.ResearchRead]
  case object GetArticle
      extends ArticleOperations[(Slug, Article.Brief, Option[Article.Parts]), Article.Shown]
      with Requires[Permission.ResearchRead]
  case object CoverageOf extends ArticleOperations[Slug, Coverage] with Requires[Permission.ResearchRead]
  case object ExportArticle extends ArticleOperations[Slug, Markdown] with Requires[Permission.ResearchRead]
  case object ImportArticle extends ArticleOperations[Import, Import.Result] with Requires[Permission.ResearchWrite]
  case object NotePlacement extends ArticleOperations[Import, Import.Placement] with Requires[Permission.ResearchWrite]
  case object LintArticle extends ArticleOperations[Slug, FormatReport] with Requires[Permission.ResearchRead]
  case object FixArticleFormat extends ArticleOperations[Slug, FormatReport] with Requires[Permission.ResearchWrite]
  case object PutArticle
      extends ArticleOperations[(Slug, Article.Put, Article.Strict), Article.Shown]
      with Requires[Permission.ResearchWrite]
  case object PatchArticle
      extends ArticleOperations[(Slug, Article.Patch, Article.Strict), Article.Shown]
      with Requires[Permission.ResearchWrite]
  case object ArticleVersions
      extends ArticleOperations[Slug, Vector[Article.Version]]
      with Requires[Permission.ResearchRead]
  case object ArticleVersion
      extends ArticleOperations[(Slug, Article.Version.Id), Article.Version.Full]
      with Requires[Permission.ResearchRead]
  case object RenameArticle
      extends ArticleOperations[(Slug, Article.Rename), Article.Renamed]
      with Requires[Permission.ResearchWrite]
  case object DeleteArticle extends ArticleOperations[Slug, Article.Deleted] with Requires[Permission.ResearchWrite]
  case object ArticleReview extends ArticleOperations[Slug, Review] with Requires[Permission.ResearchRead]
  case object CheckDraft
      extends ArticleOperations[(Slug, Draft.Asked.Check), Draft.Checked]
      with Requires[Permission.ResearchRead]
  case object LintText extends ArticleOperations[Draft.Asked.Text, FormatReport] with Requires[Permission.ResearchRead]

  override def words[I, O](declared: ArticleOperations[I, O]): Vector[Command.Word] = declared match
    case CheckDraft             => Vector(Command.Word("article"), Command.Word("check"))
    case LintText               => Vector(Command.Word("lint"), Command.Word("text"))
    case ListArticles           => Vector(Command.Word("article"), Command.Word("list"))
    case GetArticle             => Vector(Command.Word("article"), Command.Word("get"))
    case ExportArticle          => Vector(Command.Word("article"), Command.Word("export"))
    case ImportArticle          => Vector(Command.Word("article"), Command.Word("import"))
    case NotePlacement          => Vector(Command.Word("article"), Command.Word("note"), Command.Word("placement"))
    case PutArticle             => Vector(Command.Word("article"), Command.Word("put"))
    case PatchArticle           => Vector(Command.Word("article"), Command.Word("patch"))
    case RenameArticle          => Vector(Command.Word("article"), Command.Word("rename"))
    case DeleteArticle          => Vector(Command.Word("article"), Command.Word("delete"))
    case CoverageOf             => Vector(Command.Word("article"), Command.Word("coverage"))
    case LintArticle            => Vector(Command.Word("article"), Command.Word("lint"))
    case FixArticleFormat       => Vector(Command.Word("article"), Command.Word("lint"), Command.Word("fix"))
    case ArticleVersions        => Vector(Command.Word("article"), Command.Word("versions"))
    case ArticleVersion         => Vector(Command.Word("article"), Command.Word("version"))
    case ArticleReview          => Vector(Command.Word("article"), Command.Word("review"))
    case Slugs | SourceArticles =>
      Command.Word.of(operation(declared).id)

  def markdown[I, O](declared: ArticleOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Slugs            => Markdown.lines(answer.map(_.shown))
    case SourceArticles   => citing(asked, answer)
    case ListArticles     => Listing.markdown(answer)
    case GetArticle       => Article.Shown.markdown(answer, asked._3)
    case CoverageOf       => Coverage.markdown(answer)
    case ExportArticle    => answer
    case ImportArticle    => Import.Result.markdown(answer)
    case NotePlacement    => Markdown.lines(Vector(s"${answer.kind.shown}/${answer.slug.shown}.md"))
    case LintArticle      => FormatMarkdown.report(answer)
    case FixArticleFormat => FormatMarkdown.report(answer)
    case PutArticle       => Article.Shown.markdown(answer)
    case PatchArticle     => Article.Shown.markdown(answer)
    case ArticleVersions  => Article.Version.markdown(asked, answer)
    case ArticleVersion   => Article.Version.markdown(answer)
    case RenameArticle    => Article.Renamed.markdown(answer)
    case DeleteArticle    => Article.Deleted.markdown(answer)
    case ArticleReview    => Review.markdown(answer)
    case CheckDraft       => Draft.Checked.markdown(answer)
    case LintText         => FormatMarkdown.report(answer)

  private def citing(citekey: Citekey, found: Vector[Backlink]): Markdown =
    if found.isEmpty then Markdown.lines(Vector(s"_No article cites ${citekey.shown}._"))
    else Markdown.lines(found.map(backlink => s"- [${backlink.title.shown}](/article/${backlink.id.shown})"))

  def operations: Vector[Catalogue.Declared[ArticleOperations, ?, ?]] =
    val slugs: Catalogue.Declared[ArticleOperations, ?, ?] = declare(Slugs)
    val citing: Catalogue.Declared[ArticleOperations, ?, ?] = declare(SourceArticles)
    val list: Catalogue.Declared[ArticleOperations, ?, ?] = declare(ListArticles)
    val get: Catalogue.Declared[ArticleOperations, ?, ?] = declare(GetArticle)
    val coverage: Catalogue.Declared[ArticleOperations, ?, ?] = declare(CoverageOf)
    val lint: Catalogue.Declared[ArticleOperations, ?, ?] = declare(LintArticle)
    val fixed: Catalogue.Declared[ArticleOperations, ?, ?] = declare(FixArticleFormat)
    val put: Catalogue.Declared[ArticleOperations, ?, ?] = declare(PutArticle)
    val patch: Catalogue.Declared[ArticleOperations, ?, ?] = declare(PatchArticle)
    val versions: Catalogue.Declared[ArticleOperations, ?, ?] = declare(ArticleVersions)
    val version: Catalogue.Declared[ArticleOperations, ?, ?] = declare(ArticleVersion)
    val rename: Catalogue.Declared[ArticleOperations, ?, ?] = declare(RenameArticle)
    val delete: Catalogue.Declared[ArticleOperations, ?, ?] = declare(DeleteArticle)
    val review: Catalogue.Declared[ArticleOperations, ?, ?] = declare(ArticleReview)
    val check: Catalogue.Declared[ArticleOperations, ?, ?] = declare(CheckDraft)
    val text: Catalogue.Declared[ArticleOperations, ?, ?] = declare(LintText)
    val exported: Catalogue.Declared[ArticleOperations, ?, ?] = declare(ExportArticle)
    val imported: Catalogue.Declared[ArticleOperations, ?, ?] = declare(ImportArticle)
    val placement: Catalogue.Declared[ArticleOperations, ?, ?] = declare(NotePlacement)
    Vector(
      slugs,
      citing,
      list,
      get,
      put,
      patch,
      rename,
      delete,
      check,
      exported,
      imported,
      placement,
      coverage,
      review,
      versions,
      version,
      lint,
      fixed,
      text
    )

  override def guidance[I, O](declared: ArticleOperations[I, O]): Option[Operation.Guidance] = declared match
    case ExportArticle =>
      Some(
        Operation.Guidance(
          "Export an article as the Markdown note it would be in wiki/<kind>/<slug>.md: YAML frontmatter, " +
            "the body and the generated Not used and Method sections from its recorded filter. The filter, " +
            "extra queries and reasons travel in the frontmatter. An old slug exports the article under its " +
            "current slug; an unknown article is not found."
        )
      )
    case ListArticles =>
      Some(
        Operation.Guidance(
          "List/search the compiled articles. `kind` filters to concept|myth|culture|region|timeline|report|index, " +
            "`title` to a title substring, `text` is full text over the article's title, summary and body " +
            "(websearch syntax: \"phrase\", -not, or) plus a title substring, so an unfinished word still finds a " +
            "title; the other filters (`q`, `tag`, `topic`, `status`, `author`, `place`, years, `from`/`to`) select " +
            "the SOURCES as search does, and the list keeps the articles citing at least one of them. Ranked by " +
            "relevance with `text`, else by kind and title; `total` counts every match, `limit`/`offset` page it. " +
            "Start here before compiling anything: an article on the topic may already exist, in which case you " +
            "extend it with patch_article rather than starting a new one."
        )
      )
    case GetArticle =>
      Some(
        Operation.Guidance(
          "Fetch one compiled article by slug (an old slug reads the article it was renamed to; case is ignored). " +
            "`parts` (default: all) selects which sections to return: body (the Markdown prose), summary (the " +
            "one-paragraph lede), cited (sources it cites with title/year/status — teasers truncated to 200 chars, " +
            "markdown stripped), backlinks (other articles linking TO it — same teaser format), coverage (the " +
            "generated Not used list and Method note, from the article's recorded filter; see article_coverage). " +
            "Pass a comma-separated list to get several parts (e.g. `parts: \"body,cited\"`); a part it does not " +
            "know is left out. `brief` leaves out the formatting check and the coverage, the cheap read a preview " +
            "needs. Links are Obsidian wikilinks: [[citekey]] cites a source, [[other_slug]] points at another " +
            "article. Read the article before patching it; extend it with patch_article, never by re-uploading it."
        )
      )
    case CoverageOf =>
      Some(
        Operation.Guidance(
          "The coverage of one article, computed by code from the filter it records: how many sources the filter " +
            "returns, which of them the body cites, every other one with its stored reason (or 'not yet assessed'), " +
            "the status breakdown, the disagreement edges (challenges, refutes, updates, superseded_by) touching the " +
            "cited sources, the further searches, and the DRIFT — sources neither cited nor given a reason, reasons " +
            "that went stale; the CRITIQUE CHECKLIST (Disagreements checked: each edge touching a cited source, " +
            "addressed when both sources are cited in one paragraph, reasoned when a critique reason is stored, else " +
            "open). Then the Not used list and Method note exactly as the page generates them. An article that " +
            "records no filter has none (set it with patch_article `filter`)."
        )
      )
    case PutArticle =>
      Some(
        Operation.Guidance(
          "Create or REPLACE a whole article under one slug (lower-case, underscores: sea_peoples). Idempotent and " +
            "destructive — everything you omit is erased — so use it to CREATE an article or to deliberately rewrite " +
            "one from scratch; a replaced body and summary are kept as a version. `kind` is concept|myth|culture|" +
            "region|timeline|report|index, `body` is the Markdown, `summary` is the one-paragraph lede (omit it and " +
            "the first paragraph is used), periodStart/periodEnd are signed years, BCE negative, `filter` is the " +
            "search the article is compiled from and `reasons` say why it leaves a source of that filter out. An old " +
            "slug writes the article it was renamed to. With strict, a formatting error refuses the write. An " +
            "unknown key is refused, naming it."
        )
      )
    case PatchArticle =>
      Some(
        Operation.Guidance(
          "Extend or correct an existing article: send ONLY what changes, everything else is left exactly as it " +
            "is. `append` adds Markdown — at the end by default, or under a named `section` heading (e.g. " +
            "`section:\"## Disagreements\"`; a section the body lacks is refused) so the new content lands in the " +
            "right place without a full body rewrite. `body` rewrites the prose, `title`, `summary`, `kind`, " +
            "`regions`, `period{start,end}` and `tags{add,remove,replace}` touch just themselves. `filter` replaces " +
            "the filter the article is compiled from ({} clears it); `reasons` [{citekey, reason}] sets why each " +
            "named source of that filter is left out (an empty reason removes one). `critiqueReasons` " +
            "[{src, dst, reason}] sets why one disagreement of the critique checklist (an edge src→dst of kind " +
            "challenges/refutes/updates/superseded_by) does not bear on the article (empty removes; stored beside " +
            "the article, it leaves updatedAt as it is). Pass ifUpdatedAt with the updatedAt you last read to be " +
            "told — instead of silently clobbering — when someone else changed the article meanwhile. A changed " +
            "article keeps its replaced body and summary as a version. With strict, a formatting error in the " +
            "patched article refuses the write. An unknown key is refused, naming it."
        )
      )
    case ArticleVersions =>
      Some(
        Operation.Guidance(
          "List the edit history of one article (newest first, at most limits.article-versions, 20 by default): " +
            "version id, the " +
            "time the replaced text was saved and archived, its word count and the first 200 characters of its " +
            "summary. Use it to see how an article changed over time, or to find the version id of a body you want " +
            "to recover with `article_version`. An old slug lists the article it was renamed to; an unknown " +
            "article is not found, an article never rewritten has no versions."
        )
      )
    case ArticleVersion =>
      Some(
        Operation.Guidance(
          "Fetch the full body and summary of one historical version of an article, by the version id " +
            "`article_versions` lists. Use it to read what the article said before a rewrite, or to recover text " +
            "that a bad patch overwrote. An unknown article and an unknown version are told apart."
        )
      )
    case RenameArticle =>
      Some(
        Operation.Guidance(
          "Give an article a new slug — versions, links and every [[old]] in other articles follow. The old slug " +
            "stays an alias: every read and every write that names it (put, patch, delete, rename, a reference) goes " +
            "to the record under its new slug, and the answer names the new slug."
        )
      )
    case DeleteArticle =>
      Some(
        Operation.Guidance(
          "Remove one article with its versions, its links, its old slugs and its critique reasons; an old slug " +
            "deletes the article it was renamed to. Other articles' [[links]] to it are left as written."
        )
      )
    case ArticleReview =>
      Some(
        Operation.Guidance(
          "Where one article stands with the review panel (rules reviewer, cold reader, skeptic, mechanical checks): " +
            "its state (unreviewed, queued, in-review with the round, passed, majors-open, stopped) with what it " +
            "means, the review manager's last outcome, the research goals that link the article with their stage, " +
            "the approvals about it that wait for a person, and its review history from the review ledger — every " +
            "finding by run and round, with reviewer, kind, place, problem and what became of it (fixed, rejected " +
            "with the record's sentence, won't fix, still open). An old slug reads the article it was renamed to; a " +
            "review ledger that no longer reads is a fault, never an empty history. Reading it starts no review."
        )
      )
    case CheckDraft =>
      Some(
        Operation.Guidance(
          "Dry-run a change to an article and see what the review checks would say — nothing is written. `edits` " +
            "are applied in order to the CURRENT stored body: each is {op: replace|insertAfter|insertBefore|delete, " +
            "anchor: text copied exactly from the body (it must occur once; whitespace is normalised), text}. Or pass " +
            "`body`, a whole draft, instead (the article need not exist yet). The answer: each edit's fate (applies, " +
            "or why not), then the problems of the result — links to nothing, uncited paragraphs, a Sources cited " +
            "heading, banned filler, formatting errors it introduces — and whether one is fatal. These are exactly the " +
            "checks code runs on a review fixer's answer."
        )
      )
    case LintText =>
      Some(
        Operation.Guidance(
          "Check Markdown that is not stored yet as the field it is about to be: `field` body (an article's body, " +
            "the default), summary or notes, its [[links]] resolved as a stored record's are. With `fix: true` the " +
            "wording-safe repairs are applied first and the repaired text comes back in `text`. Nothing is written."
        )
      )
    case Slugs | SourceArticles | LintArticle | FixArticleFormat | ImportArticle | NotePlacement => None

  private def listing: Input[Listing.Asked] =
    Input
      .triple(
        Input.triple(
          Input.sextuple(
            Input.query(
              query[Option[Search.Words]]("q").description("The cited sources' full text, as search's q")
            ),
            Input.query(query[List[Search.Tag]]("tag").description("A cited source carries ALL of them")),
            Input.query(query[List[Search.Author]]("author").description("A cited source's author, ANY of them")),
            Input.query(query[List[Search.Place]]("place").description("A cited source's place, ANY of them")),
            Input.query(query[List[Search.Topic]]("topic").description("A cited source's topics, ALL of them")),
            Input.query(query[List[Search.Status]]("status").description("A cited source's status, ANY of them"))
          ),
          Input.sextuple(
            Input.query(query[Option[Year]]("yearFrom").description("A cited source's earliest publication year")),
            Input.query(query[Option[Year]]("yearTo").description("A cited source's latest publication year")),
            Input.query(query[Option[Year]]("from").description("A cited source's deep-time start, signed year")),
            Input.query(query[Option[Year]]("to").description("A cited source's deep-time end, signed year")),
            Input.query(query[Option[Finding.Degrees]]("minLon").description("West longitude of a cited finding")),
            Input.query(query[Option[Finding.Degrees]]("minLat").description("South latitude of a cited finding"))
          ),
          Input.sextuple(
            Input.query(query[Option[Finding.Degrees]]("maxLon").description("East longitude of a cited finding")),
            Input.query(query[Option[Finding.Degrees]]("maxLat").description("North latitude of a cited finding")),
            Input.query(query[Option[Search.Count]]("limit").description("Articles per page, capped by configuration")),
            Input.query(query[Option[Search.Count]]("offset").description("Skip this many articles")),
            Input.query(query[Option[Search.TitlePart]]("title").description("The article's title, a substring")),
            Input.query(query[Option[Article.Kind]]("kind").description("concept|myth|culture|region|timeline|…"))
          )
        ),
        Input.query(
          query[Option[Listing.Text]]("text").description("Full text over the article's title, summary and body")
        ),
        Input.query(
          query[Option[Listing.Goal]]("goal").description("A cited source is linked to this goal")
        )
      )
      .map(tuple =>
        Listing.Asked(
          sources = Search.Asked(
            q = tuple._1._1._1,
            tag = tuple._1._1._2,
            author = tuple._1._1._3,
            place = tuple._1._1._4,
            topic = tuple._1._1._5,
            status = tuple._1._1._6,
            yearFrom = tuple._1._2._1,
            yearTo = tuple._1._2._2,
            from = tuple._1._2._3,
            to = tuple._1._2._4,
            minLon = tuple._1._2._5,
            minLat = tuple._1._2._6,
            maxLon = tuple._1._3._1,
            maxLat = tuple._1._3._2,
            sort = None,
            limit = tuple._1._3._3,
            offset = tuple._1._3._4,
            title = tuple._1._3._5,
            goal = None
          ),
          kind = tuple._1._3._6,
          text = tuple._2,
          goal = tuple._3
        )
      )(asked =>
        val sources = asked.sources
        (
          (
            (sources.q, sources.tag, sources.author, sources.place, sources.topic, sources.status),
            (sources.yearFrom, sources.yearTo, sources.from, sources.to, sources.minLon, sources.minLat),
            (sources.maxLon, sources.maxLat, sources.limit, sources.offset, sources.title, asked.kind)
          ),
          asked.text,
          asked.goal
        )
      )

  private def listed: KindlingsJsonValueCodec[Vector[Slug]] = summon[KindlingsJsonValueCodec[Vector[Slug]]]
  private def shape: KindlingsSchema[Vector[Slug]] = summon[KindlingsSchema[Vector[Slug]]]
  private def backlinksListed: KindlingsJsonValueCodec[Vector[Backlink]] =
    summon[KindlingsJsonValueCodec[Vector[Backlink]]]
  private def backlinksShape: KindlingsSchema[Vector[Backlink]] = summon[KindlingsSchema[Vector[Backlink]]]
  private def versionsListed: KindlingsJsonValueCodec[Vector[Article.Version]] =
    summon[KindlingsJsonValueCodec[Vector[Article.Version]]]
  private def versionsShape: KindlingsSchema[Vector[Article.Version]] = summon[KindlingsSchema[Vector[Article.Version]]]

  def operation[I, O](declared: ArticleOperations[I, O]): Operation[I, O] = declared match
    case NotePlacement =>
      Operation(
        id = Operation.Id("article_note_placement"),
        summary = Operation.Summary("read a note's slug and kind through the shared note reader without writing"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("the CLI follows a note import without parsing YAML on the client")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Import]).at("api", "articles", "note-placement"),
          Output.body(Operation.json[Import.Placement])
        )
      )
    case ImportArticle =>
      Operation(
        id = Operation.Id("import_article"),
        summary = Operation.Summary("import one article note; skip a newer stored article unless force is true"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("note imports serve the client file commands and seed; master exposes no MCP import tool")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Import]).at("api", "articles", "import"),
          Output.body(Operation.json[Import.Result])
        )
      )
    case ExportArticle =>
      Operation(
        id = Operation.Id("export_article"),
        summary = Operation.Summary("the article as its Markdown note, with frontmatter and generated coverage"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .capture(path[Slug]("slug").description("The article's slug"))
            .at("api", "articles")
            .followedBy("export"),
          Output.body(stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]]))
        )
      )
    case Slugs =>
      Operation(
        id = Operation.Id("article_slugs"),
        summary = Operation.Summary("every article slug in byte order"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("the completion list also supplies the CLI's directory export")
        ),
        exchange = Exchange.get(
          Input.empty.at("api", "article-slugs"),
          Output.body(Operation.json[Vector[Slug]](using listed, shape))
        )
      )
    case SourceArticles =>
      Operation(
        id = Operation.Id("source_articles"),
        summary = Operation.Summary("the articles that cite a source, by title; an unknown citekey is not found"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the reading pane lists a source's citing articles; get_source's view lists them for agents")
        ),
        exchange = Exchange.get(
          Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("articles"),
          Output.body(Operation.json[Vector[Backlink]](using backlinksListed, backlinksShape))
        )
      )
    case ListArticles =>
      Operation(
        id = Operation.Id("list_articles"),
        summary = Operation.Summary(
          "the compiled articles by kind, title and full text, or citing the sources a filter selects, with the total"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(listing.at("api", "articles"), Output.body(Operation.json[Listing]))
      )
    case GetArticle =>
      Operation(
        id = Operation.Id("get_article"),
        summary =
          Operation.Summary("one article with its backlinks, the sources it cites, its formatting and coverage"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.triple(
            Input.capture(path[Slug]("slug").description("The article's slug")).at("api", "articles"),
            Input.query(
              query[Article.Brief]("brief")
                .default(Article.Brief(literal = false))
                .description("true leaves out the formatting check and the coverage")
            ),
            Input.query(
              query[Option[Article.Parts]]("parts")
                .description("body, summary, coverage, cited, backlinks: the Markdown's parts, comma-separated")
            )
          ),
          Output.body(Operation.json[Article.Shown])
        )
      )
    case CoverageOf =>
      Operation(
        id = Operation.Id("article_coverage"),
        summary = Operation.Summary(
          "the article's filter against the corpus: sources cited, not used (with reasons), statuses, edges, " +
            "drift, the critique checklist (disagreements checked), and the generated sections"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .capture(path[Slug]("slug").description("The article's slug"))
            .at("api", "articles")
            .followedBy("coverage"),
          Output.body(Operation.json[Coverage])
        )
      )
    case LintArticle =>
      Operation(
        id = Operation.Id("article_lint"),
        summary = Operation.Summary(
          "formatting problems in an article's body and summary, its wikilinks resolved as its page resolves them"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("master's lint tool combines subjects; its article endpoints serve scripts and the CLI")
        ),
        exchange = Exchange.get(
          Input
            .capture(path[Slug]("slug").description("The article's slug"))
            .at("api", "articles")
            .followedBy("lint"),
          Output.body(Operation.json[FormatReport])
        )
      )
    case PutArticle =>
      Operation(
        id = Operation.Id("put_article"),
        summary = Operation.Summary("create an article, or replace the whole of one, under a slug"),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.triple(
            Input.capture(path[Slug]("slug").description("The article's slug")).at("api", "articles"),
            Input.body(Operation.json[Article.Put]),
            Input.query(query[Article.Strict]("strict").default(Article.Strict(literal = false)))
          ),
          Output.body(Operation.json[Article.Shown])
        )
      )
    case PatchArticle =>
      Operation(
        id = Operation.Id("patch_article"),
        summary = Operation.Summary("change only the named parts of an article"),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.triple(
            Input.capture(path[Slug]("slug").description("The article's slug")).at("api", "articles"),
            Input.body(Operation.json[Article.Patch]),
            Input.query(query[Article.Strict]("strict").default(Article.Strict(literal = false)))
          ),
          Output.body(Operation.json[Article.Shown])
        )
      )
    case ArticleVersions =>
      Operation(
        id = Operation.Id("article_versions"),
        summary = Operation.Summary("the newest saved versions of an article, newest first"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .capture(path[Slug]("slug").description("The article's slug"))
            .at("api", "articles")
            .followedBy("versions"),
          Output.body(Operation.json[Vector[Article.Version]](using versionsListed, versionsShape))
        )
      )
    case ArticleVersion =>
      Operation(
        id = Operation.Id("article_version"),
        summary = Operation.Summary("one saved version of an article, its whole body"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.pair(
            Input
              .capture(path[Slug]("slug").description("The article's slug"))
              .at("api", "articles")
              .followedBy("versions"),
            Input.capture(path[Article.Version.Id]("versionId").description("The version id from article_versions"))
          ),
          Output.body(Operation.json[Article.Version.Full])
        )
      )
    case RenameArticle =>
      Operation(
        id = Operation.Id("rename_article"),
        summary = Operation.Summary("give an article a new slug; the old one stays its alias"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input
              .capture(path[Slug]("slug").description("The article's slug"))
              .at("api", "articles")
              .followedBy("rename"),
            Input.body(Operation.json[Article.Rename])
          ),
          Output.body(Operation.json[Article.Renamed])
        )
      )
    case DeleteArticle =>
      Operation(
        id = Operation.Id("delete_article"),
        summary = Operation.Summary("delete an article with its versions, links, old slugs and critique reasons"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("dropping compiled knowledge is the person's decision; master offered agents no tool for it")
        ),
        exchange = Exchange.delete(
          Input.capture(path[Slug]("slug").description("The article's slug")).at("api", "articles"),
          Output.body(Operation.json[Article.Deleted])
        )
      )
    case ArticleReview =>
      Operation(
        id = Operation.Id("article_review"),
        summary = Operation.Summary(
          "an article's review state, the review manager's last word, its goals, the approvals waiting for a person " +
            "and its review history by run and round"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .capture(path[Slug]("slug").description("The article's slug"))
            .at("api", "articles")
            .followedBy("review"),
          Output.body(Operation.json[Review])
        )
      )
    case CheckDraft =>
      Operation(
        id = Operation.Id("check_edits"),
        summary = Operation.Summary(
          "check edits to an article, or a whole draft, as the review checks a fixer's answer; nothing is written"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input
              .capture(path[Slug]("slug").description("The article's slug"))
              .at("api", "articles")
              .followedBy("check"),
            Input.body(Operation.json[Draft.Asked.Check])
          ),
          Output.body(Operation.json[Draft.Checked])
        )
      )
    case LintText =>
      Operation(
        id = Operation.Id("lint_text"),
        summary = Operation.Summary(
          "check unsaved Markdown as an article's body, a summary or a source's notes; fix returns the repaired text"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Draft.Asked.Text]).at("api", "lint", "text"),
          Output.body(Operation.json[FormatReport])
        )
      )
    case FixArticleFormat =>
      Operation(
        id = Operation.Id("article_lint_fix"),
        summary = Operation.Summary(
          "apply wording-safe formatting repairs to an article's body and summary, written only if it is unchanged"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("master's lint tool combines subjects; its article endpoints serve scripts and the CLI")
        ),
        exchange = Exchange.post(
          Input
            .capture(path[Slug]("slug").description("The article's slug"))
            .at("api", "articles")
            .followedBy("lint", "fix"),
          Output.body(Operation.json[FormatReport])
        )
      )
