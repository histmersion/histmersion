package com.histmersion.api.research.articles

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.{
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
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

sealed trait ArticleOperations[I, O]

object ArticleOperations extends Catalogue[ArticleOperations], Rendered[ArticleOperations]:
  case object Slugs extends ArticleOperations[Unit, Vector[Slug]] with Requires[Permission.ResearchRead]

  def markdown[I, O](declared: ArticleOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Slugs => Markdown.lines(answer.map(_.shown))

  def operations: Vector[Catalogue.Declared[ArticleOperations, ?, ?]] = Vector(declare(Slugs))

  private def listed: KindlingsJsonValueCodec[Vector[Slug]] = summon[KindlingsJsonValueCodec[Vector[Slug]]]
  private def shape: KindlingsSchema[Vector[Slug]] = summon[KindlingsSchema[Vector[Slug]]]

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
