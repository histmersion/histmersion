package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Written(
    file: Written.File,
    changed: Vector[Field.Key],
    unchanged: Vector[Field.Key],
    backup: Option[Written.Backup],
    version: Page.Version,
    created: Written.Created,
    restart: Vector[Written.RestartNote],
    warnings: Vector[Written.Warning],
    reload: Option[Written.ReloadReport],
    restartable: Page.Restartable
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Written:
  type File = File.T
  object File extends Newtype[String, Pure]

  type Backup = Backup.T
  object Backup extends Newtype[String, Pure]

  type Created = Created.T
  object Created extends Newtype[Boolean, Pure]

  type Warning = Warning.T
  object Warning extends Newtype[String, Pure]

  final case class RestartNote(key: Field.Key, why: Field.Restart) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class ReloadReport(
      published: ReloadReport.Published,
      generation: ReloadReport.Generation,
      applied: Vector[Field.Key],
      restartOnly: Vector[Field.Key],
      rebuilt: Vector[ReloadReport.Part],
      plugins: Vector[ReloadReport.Part],
      draining: Vector[ReloadReport.Part],
      errors: Vector[ReloadReport.Line],
      warnings: Vector[ReloadReport.Line],
      file: Option[File]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object ReloadReport:
    type Published = Published.T
    object Published extends Newtype[Boolean, Pure]

    type Generation = Generation.T
    object Generation extends Newtype[Long, Pure]

    type Part = Part.T
    object Part extends Newtype[String, Pure]

    type Line = Line.T
    object Line extends Newtype[String, Pure]
