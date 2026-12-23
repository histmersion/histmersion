package com.histmersion
package domain.research.stored

import domain.automation.managers.Manager
import domain.automation.subjects.{OpenWork, Proposal}
import domain.research.articles.Article
import domain.research.workflows.{PlannedCompiles, SeedManagerKind}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

object CompileSpecs extends PlannedCompiles.Specs, SeedManagerKind.Specs:
  def read(state: Manager.Item.State): Option[PlannedCompiles.Spec] =
    spec(state).map(found => PlannedCompiles.Spec(found.title, found.filter))

  def spec(state: Manager.Item.State): Option[SeedManagerKind.Compile] =
    try
      Option(readFromString[CompileSpecs.State](Text.of(state)))
        .flatMap(_.spec)
        .map(spec => SeedManagerKind.Compile(spec.title, spec.kind, spec.filter.map(_.filter)))
    catch case _: JsonReaderException => None

  def planned(article: Proposal.Article): Manager.Item.State =
    Text.state(
      writeToString(
        Planned(
          PlannedSpec(
            why = article.why,
            kind = article.kind,
            title = article.title,
            filter = PlannedFilter(
              query = article.filter.query,
              topics = article.filter.topics,
              tags = article.filter.tags,
              status = article.filter.status,
              places = article.filter.places,
              authors = article.filter.authors,
              from = article.filter.from,
              to = article.filter.to,
              extraQueries = article.filter.extraQueries
            )
          )
        )
      )
    )

  final private case class Written(
      title: Article.Title,
      kind: Option[Article.Kind.Word],
      filter: Option[CoverageStored]
  ) derives KindlingsJsonValueCodec

  final private case class State(spec: Option[Written]) derives KindlingsJsonValueCodec

  final private case class PlannedFilter(
      query: Option[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      tags: Vector[OpenWork.Text],
      status: Vector[OpenWork.Text],
      places: Vector[OpenWork.Text],
      authors: Vector[OpenWork.Text],
      from: Option[OpenWork.Number],
      to: Option[OpenWork.Number],
      extraQueries: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec

  final private case class PlannedSpec(
      why: OpenWork.Text,
      kind: OpenWork.Text,
      title: OpenWork.Text,
      filter: PlannedFilter
  ) derives KindlingsJsonValueCodec

  final private case class Planned(spec: PlannedSpec) derives KindlingsJsonValueCodec

  private object Text extends Newtype[String, Pure]:
    private[CompileSpecs] def of(state: Manager.Item.State): String = unwrap(lift.carried(state))
    private[CompileSpecs] def state(document: String): Manager.Item.State =
      Manager.Item.State.lift.carried(carry(document))
