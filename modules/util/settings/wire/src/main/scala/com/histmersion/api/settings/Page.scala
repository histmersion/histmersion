package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Page(
    file: Option[Page.Path],
    exists: Page.Exists,
    version: Page.Version,
    sections: Vector[Page.Section],
    problems: Vector[Page.Problem],
    restartable: Page.Restartable,
    setupDue: Page.SetupDue
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Page:
  final case class Section(id: Field.Section, doc: Field.Doc, fields: Vector[Field])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Path = Path.T
  object Path extends Newtype[String, Pure]

  type Exists = Exists.T
  object Exists extends Newtype[Boolean, Pure]

  type Version = Version.T
  object Version extends Newtype[String, Pure]

  type Problem = Problem.T
  object Problem extends Newtype[String, Pure]

  type Restartable = Restartable.T
  object Restartable extends Newtype[Boolean, Pure]

  type SetupDue = SetupDue.T
  object SetupDue extends Newtype[Boolean, Pure]
