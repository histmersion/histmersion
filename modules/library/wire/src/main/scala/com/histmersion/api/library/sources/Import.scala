package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.Strict.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Import(
    text: Import.Text,
    citekey: Option[Citekey],
    body: Option[Source.Scan],
    mtime: Option[Import.Mtime],
    force: Option[Import.Force]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Import:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Mtime = Mtime.T
  object Mtime extends Newtype[Long, Pure]

  type Force = Force.T
  object Force extends Newtype[Boolean, Pure]
