package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.WireConfig.given
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import api.library.Citekey
import api.library.formatting.{FormatMarkdown, FormatReport}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, query}

sealed trait ArticleOperations[I, O]

object ArticleOperations extends Catalogue[ArticleOperations], Rendered[ArticleOperations]:
  case object Slugs extends ArticleOperations[Unit, Vector[Slug]] with Requires[Permission.ResearchRead]
  case object SourceArticles extends ArticleOperations[Citekey, Vector[Backlink]] with Requires[Permission.ResearchRead]
  case object CoverageOf extends ArticleOperations[Slug, Coverage] with Requires[Permission.ResearchRead]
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

  override def words[I, O](declared: ArticleOperations[I, O]): Vector[Command.Word] = declared match
    case PutArticle    => Vector(Command.Word("article"), Command.Word("put"))
    case PatchArticle  => Vector(Command.Word("article"), Command.Word("patch"))
    case RenameArticle => Vector(Command.Word("article"), Command.Word("rename"))
    case DeleteArticle => Vector(Command.Word("article"), Command.Word("delete"))
    case Slugs | SourceArticles | CoverageOf | LintArticle | FixArticleFormat | ArticleVersions | ArticleVersion |
        ArticleReview =>
      Command.Word.of(operation(declared).id)

  def markdown[I, O](declared: ArticleOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Slugs            => Markdown.lines(answer.map(_.shown))
    case SourceArticles   => citing(asked, answer)
    case CoverageOf       => Coverage.markdown(answer)
    case LintArticle      => FormatMarkdown.report(answer)
    case FixArticleFormat => FormatMarkdown.report(answer)
    case PutArticle       => Article.Shown.markdown(answer)
    case PatchArticle     => Article.Shown.markdown(answer)
    case ArticleVersions  => Article.Version.markdown(asked, answer)
    case ArticleVersion   => Article.Version.markdown(answer)
    case RenameArticle    => Article.Renamed.markdown(answer)
    case DeleteArticle    => Article.Deleted.markdown(answer)
    case ArticleReview    => Review.markdown(answer)

  private def citing(citekey: Citekey, found: Vector[Backlink]): Markdown =
    if found.isEmpty then Markdown.lines(Vector(s"_No article cites ${citekey.shown}._"))
    else Markdown.lines(found.map(backlink => s"- [${backlink.title.shown}](/article/${backlink.id.shown})"))

  def operations: Vector[Catalogue.Declared[ArticleOperations, ?, ?]] =
    val slugs: Catalogue.Declared[ArticleOperations, ?, ?] = declare(Slugs)
    val citing: Catalogue.Declared[ArticleOperations, ?, ?] = declare(SourceArticles)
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
    Vector(slugs, citing, put, patch, rename, delete, coverage, review, versions, version, lint, fixed)

  override def guidance[I, O](declared: ArticleOperations[I, O]): Option[Operation.Guidance] = declared match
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
    case Slugs | SourceArticles | LintArticle | FixArticleFormat => None

  private def listed: KindlingsJsonValueCodec[Vector[Slug]] = summon[KindlingsJsonValueCodec[Vector[Slug]]]
  private def shape: KindlingsSchema[Vector[Slug]] = summon[KindlingsSchema[Vector[Slug]]]
  private def backlinksListed: KindlingsJsonValueCodec[Vector[Backlink]] =
    summon[KindlingsJsonValueCodec[Vector[Backlink]]]
  private def backlinksShape: KindlingsSchema[Vector[Backlink]] = summon[KindlingsSchema[Vector[Backlink]]]
  private def versionsListed: KindlingsJsonValueCodec[Vector[Article.Version]] =
    summon[KindlingsJsonValueCodec[Vector[Article.Version]]]
  private def versionsShape: KindlingsSchema[Vector[Article.Version]] = summon[KindlingsSchema[Vector[Article.Version]]]

  def operation[I, O](declared: ArticleOperations[I, O]): Operation[I, O] = declared match
    case Slugs =>
      Operation(
        id = Operation.Id("article_slugs"),
        summary = Operation.Summary("every article slug in byte order"),
        surfaces =
          Surfaces.Only(NonEmptyVector.one(Surface.Rest), Rationale("the wiki's completion list is a REST read")),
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
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("renaming compiled knowledge is the person's decision; master offered agents no tool for it")
        ),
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
