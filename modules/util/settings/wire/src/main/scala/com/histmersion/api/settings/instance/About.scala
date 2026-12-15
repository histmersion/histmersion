package com.histmersion
package api.settings.instance

import api.settings.Field
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant, LocalDate}

final case class About(
    name: Info.Name,
    build: About.Build,
    health: Health,
    jobs: About.Jobs,
    problems: Vector[About.Problem],
    configFile: About.ConfigFile,
    acquireRecheck: Option[About.Recheck],
    upstreams: Vector[About.Upstream]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object About:
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]
  type Amount = Amount.T
  object Amount extends Newtype[Long, Pure]:
    def days(period: Duration): Amount = carry(period.toDays)

  final case class Recheck(
      closedWeek: Jobs.Count,
      due: Jobs.Count,
      enabled: Enabled,
      everyDays: Amount,
      fetchedToday: Jobs.Count,
      fetchedWeek: Jobs.Count,
      job: Option[Text],
      nextPass: Option[Text],
      note: Option[Text],
      perDay: Jobs.Count,
      triedToday: Jobs.Count,
      withDoi: Jobs.Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Upstream(
      blockedUntil: Option[At],
      blockedWhy: Option[Text],
      dailyTokens: Amount,
      day: LocalDate,
      lookupTokens: Amount,
      observedAt: Option[At],
      perMinute: Amount,
      rateLimit: Option[Amount],
      rateRemaining: Option[Amount],
      searchDailyTokens: Amount,
      searchTokens: Amount,
      upstream: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Inspections(recheck: Option[Recheck], upstreams: Vector[Upstream])
  object Inspections:
    def none: Inspections = Inspections(None, Vector.empty)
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
