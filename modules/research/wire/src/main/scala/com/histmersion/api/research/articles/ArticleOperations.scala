package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.WireConfig.given
import api.kernel.operation.{
  Catalogue,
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
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.path

sealed trait ArticleOperations[I, O]

object ArticleOperations extends Catalogue[ArticleOperations], Rendered[ArticleOperations]:
  case object Slugs extends ArticleOperations[Unit, Vector[Slug]] with Requires[Permission.ResearchRead]
  case object SourceArticles extends ArticleOperations[Citekey, Vector[Backlink]] with Requires[Permission.ResearchRead]

  def markdown[I, O](declared: ArticleOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Slugs          => Markdown.lines(answer.map(_.shown))
    case SourceArticles => citing(asked, answer)

  private def citing(citekey: Citekey, found: Vector[Backlink]): Markdown =
    if found.isEmpty then Markdown.lines(Vector(s"_No article cites ${citekey.shown}._"))
    else Markdown.lines(found.map(backlink => s"- [${backlink.title.shown}](/article/${backlink.id.shown})"))

  def operations: Vector[Catalogue.Declared[ArticleOperations, ?, ?]] =
    val slugs: Catalogue.Declared[ArticleOperations, ?, ?] = declare(Slugs)
    val citing: Catalogue.Declared[ArticleOperations, ?, ?] = declare(SourceArticles)
    Vector(slugs, citing)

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
