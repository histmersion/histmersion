package com.histmersion
package api.library.sources

import api.kernel.creator.Creation
import api.library.Citekey
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Import(
    text: Import.Text,
    citekey: Option[Citekey],
    body: Option[Source.Scan],
    mtime: Option[Import.Mtime],
    force: Option[Import.Force],
    figures: Option[Vector[Import.Figure]],
    createdBy: Option[Creation.By],
    via: Option[Creation.Via]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Import:
  final case class Figure(name: Figure.Name, base64: Figure.Base64) derives KindlingsJsonValueCodec, KindlingsSchema

  object Figure:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Base64 = Base64.T
    object Base64 extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Mtime = Mtime.T
  object Mtime extends Newtype[Long, Pure]

  type Force = Force.T
  object Force extends Newtype[Boolean, Pure]
