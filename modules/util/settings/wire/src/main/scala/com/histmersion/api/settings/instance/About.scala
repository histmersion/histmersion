package com.histmersion.api.settings.instance

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.settings.Field
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class About(
    name: Info.Name,
    build: About.Build,
    health: Health,
    jobs: About.Jobs,
    problems: Vector[About.Problem],
    configFile: About.ConfigFile
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object About:
  final case class Build(
      version: Info.Version,
      gitCommit: Option[Build.Commit],
      commitDate: Option[Build.Date],
      dirty: Build.Dirty,
      licence: Option[Build.Licence],
      sourceUrl: Option[Build.Source]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Build:
    type Commit = Commit.T
    object Commit extends Newtype[String, Pure]

    type Date = Date.T
    object Date extends Newtype[String, Pure]

    type Dirty = Dirty.T
    object Dirty extends Newtype[Boolean, Pure]

    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]

    type Source = Source.T
    object Source extends Newtype[String, Pure]

  final case class Jobs(
      queued: Jobs.Count,
      running: Jobs.Count,
      done: Jobs.Count,
      failed: Jobs.Count,
      paused: Jobs.Count,
      cancelled: Jobs.Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Jobs:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]

  final case class ConfigFile(path: Option[ConfigFile.Path], loaded: ConfigFile.Loaded, unknownKeys: Vector[Field.Key])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object ConfigFile:
    type Path = Path.T
    object Path extends Newtype[String, Pure]

    type Loaded = Loaded.T
    object Loaded extends Newtype[Boolean, Pure]

  type Problem = Problem.T
  object Problem extends Newtype[String, Pure]
