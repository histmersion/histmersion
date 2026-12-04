package com.histmersion.api.settings

import com.histmersion.api.kernel.operation.{Catalogue, Operation, Surfaces}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import sttp.tapir.{query, stringToPath}

enum SettingsOperations[I, O]:
  case Read extends SettingsOperations[Option[Field.Key], Page]

object SettingsOperations extends Catalogue[SettingsOperations]:
  def operations: Vector[Catalogue.Declared[SettingsOperations, ?, ?]] = Vector(declare(Read))

  def operation[I, O](declared: SettingsOperations[I, O]): Operation[I, O] = declared match
    case Read =>
      Operation(
        id = Operation.Id("settings"),
        summary = Operation.Summary("every setting with its default, its value in the file and its effective value"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "settings")
          .in(query[Option[Field.Key]]("prefix"))
          .out(Operation.json[Page])
      )
