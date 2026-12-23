package com.histmersion
package domain.research.stored

import domain.automation.managers.Manager
import domain.research.articles.Article
import domain.research.workflows.PlannedCompiles
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

object CompileSpecs extends PlannedCompiles.Specs:
  def read(state: Manager.Item.State): Option[PlannedCompiles.Spec] =
    try
      Option(readFromString[CompileSpecs.State](Text.of(state)))
        .flatMap(_.spec)
        .map(spec => PlannedCompiles.Spec(spec.title, spec.filter.map(_.filter)))
    catch case _: JsonReaderException => None

  final private case class Written(title: Article.Title, filter: Option[CoverageStored]) derives KindlingsJsonValueCodec

  final private case class State(spec: Option[Written]) derives KindlingsJsonValueCodec

  private object Text extends Newtype[String, Pure]:
    private[CompileSpecs] def of(state: Manager.Item.State): String = unwrap(lift.carried(state))
