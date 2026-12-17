package com.histmersion
package api.data.mirror

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Mirror(files: Vector[Mirror.File], prune: Vector[Mirror.Path])
    derives KindlingsJsonValueCodec,
      KindlingsSchema:
  def markdown: Markdown = Markdown.lines(
    files.map(file => s"${file.path.shown} (${file.name.shown} ${file.record.shown})") ++
      prune.map(path => s"prune ${path.shown}")
  )

object Mirror:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Record = Record.T
  object Record extends Newtype[String, Pure]

  type Path = Path.T
  object Path extends Newtype[String, Pure]

  final case class File(name: Name, record: Record, path: Path) derives KindlingsJsonValueCodec, KindlingsSchema
