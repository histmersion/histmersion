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

  override def words[I, O](declared: ArticleOperations[I, O]): Vector[Command.Word] = declared match
    case PutArticle   => Vector(Command.Word("article"), Command.Word("put"))
    case PatchArticle => Vector(Command.Word("article"), Command.Word("patch"))
    case Slugs | SourceArticles | CoverageOf | LintArticle | FixArticleFormat => Command.Word.of(operation(declared).id)

  def markdown[I, O](declared: ArticleOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Slugs            => Markdown.lines(answer.map(_.shown))
    case SourceArticles   => citing(asked, answer)
    case CoverageOf       => Coverage.markdown(answer)
    case LintArticle      => FormatMarkdown.report(answer)
    case FixArticleFormat => FormatMarkdown.report(answer)
    case PutArticle       => Article.Shown.markdown(answer)
    case PatchArticle     => Article.Shown.markdown(answer)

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
    Vector(slugs, citing, put, patch, coverage, lint, fixed)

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
    case Slugs | SourceArticles | LintArticle | FixArticleFormat => None

  private def listed: KindlingsJsonValueCodec[Vector[Slug]] = summon[KindlingsJsonValueCodec[Vector[Slug]]]
  private def shape: KindlingsSchema[Vector[Slug]] = summon[KindlingsSchema[Vector[Slug]]]
  private def backlinksListed: KindlingsJsonValueCodec[Vector[Backlink]] =
    summon[KindlingsJsonValueCodec[Vector[Backlink]]]
  private def backlinksShape: KindlingsSchema[Vector[Backlink]] = summon[KindlingsSchema[Vector[Backlink]]]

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
