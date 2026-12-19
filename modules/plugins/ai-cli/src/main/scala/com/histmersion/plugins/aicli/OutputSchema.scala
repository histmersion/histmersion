package com.histmersion
package plugins.aicli

import plugin.api.Json

import scala.language.experimental.captureChecking

final case class OutputSchema(json: Json):
  def withoutMarker: OutputSchema =
    OutputSchema(json.asObject.fold(json)(fields => Json.obj(fields.fields.filterNot(_._1 == "$schema"))))

  def render: String = json.render

object OutputSchema:
  def of(text: String): OutputSchema =
    OutputSchema(Json.parse(text).toOption.getOrElse(Json.obj(Vector.empty))).withoutMarker
