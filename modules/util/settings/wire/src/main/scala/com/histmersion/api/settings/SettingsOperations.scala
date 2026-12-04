package com.histmersion.api.settings

import com.histmersion.api.kernel.operation.{Catalogue, Operation, Surfaces}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import sttp.tapir.{query, stringToPath}

sealed trait SettingsOperations[I, O]

object SettingsOperations extends Catalogue[SettingsOperations]:
  case object Read extends SettingsOperations[Option[Field.Key], Page]
  case object Save extends SettingsOperations[Write, Written]

  def operations: Vector[Catalogue.Declared[SettingsOperations, ?, ?]] =
    val read: Catalogue.Declared[SettingsOperations, ?, ?] = declare(Read)
    val save: Catalogue.Declared[SettingsOperations, ?, ?] = declare(Save)
    Vector(read, save)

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
    case Save =>
      Operation(
        id = Operation.Id("settings_write"),
        summary = Operation.Summary("change settings in the settings file, keeping everything else written in it"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.post
          .in("api" / "settings")
          .in(Operation.json[Write])
          .out(Operation.json[Written])
      )
