package com.histmersion
package util.data.mirror

import api.data.mirror.Mirror as WireMirror
import api.kernel.Markdown
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems

final class MirrorControllers(mirror: Mirror):
  def index(only: List[WireMirror.Record])(using Granted.SettingsRead): Either[Problems, WireMirror] =
    mirror.index(only.toVector.map(Export.Record.lift.carried(_))).map { index =>
      WireMirror(
        files = index.files.map(file =>
          WireMirror.File(
            name = WireMirror.Name.lift.carried(file.name),
            record = WireMirror.Record.lift.carried(file.record),
            path = WireMirror.Path.lift.carried(file.path)
          )
        ),
        prune = index.prune.map(WireMirror.Path.lift.carried(_))
      )
    }

  def note(name: WireMirror.Name, record: WireMirror.Record)(using Granted.SettingsRead): Either[Problems, Markdown] =
    mirror
      .note(Export.Name.lift.carried(name), Export.Record.lift.carried(record))
      .map(Markdown.lift.carried(_))
