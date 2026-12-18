package com.histmersion
package api.data.diagnostics

import api.data.storage.StorageReport
import api.kernel.Markdown
import api.settings.instance.{About as Instance, Health, Info, InstanceMarkdown}
import kernel.Newtype
import kernel.boundary.json.WireConfig
import kernel.boundary.json.NewtypeJson.given
import WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object AboutView:
  final case class About(
      name: Info.Name,
      build: Instance.Build,
      health: Health,
      jobs: Instance.Jobs,
      counts: Option[About.CorpusCounts],
      problems: Vector[Instance.Problem],
      configFile: Instance.ConfigFile,
      storage: StorageReport,
      acquireRecheck: Option[Instance.Recheck],
      upstreams: Vector[Instance.Upstream]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object About:
    final case class CorpusCounts(
        sources: CorpusCounts.Count,
        findings: CorpusCounts.Count,
        articles: CorpusCounts.Count,
        events: CorpusCounts.Count,
        places: CorpusCounts.Count,
        periods: CorpusCounts.Count,
        presets: CorpusCounts.Count
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    object CorpusCounts:
      type Count = Count.T
      object Count extends Newtype[Long, Pure]

    def joined(
        instance: Instance,
        counts: Option[CorpusCounts],
        storage: StorageReport,
        problems: Vector[Instance.Problem]
    ): About = About(
      name = instance.name,
      build = instance.build,
      health = instance.health,
      jobs = instance.jobs,
      counts = counts,
      problems = instance.problems ++ problems,
      configFile = instance.configFile,
      storage = storage,
      acquireRecheck = instance.acquireRecheck,
      upstreams = instance.upstreams
    )

    def markdown(about: About): Markdown =
      val instance = Instance(
        name = about.name,
        build = about.build,
        health = about.health,
        jobs = about.jobs,
        problems = about.problems,
        configFile = about.configFile,
        acquireRecheck = about.acquireRecheck,
        upstreams = about.upstreams
      )
      val counts = about.counts.toVector.map(found =>
        s"- corpus: ${found.sources.shown} sources · ${found.findings.shown} findings · " +
          s"${found.articles.shown} articles · ${found.events.shown} events · ${found.places.shown} places · " +
          s"${found.periods.shown} periods (${found.presets.shown} presets)"
      )
      val storage = Vector("", "## Storage", "") ++ StorageReport.markdown(about.storage).shown.linesIterator.toVector
      Markdown.lines(InstanceMarkdown.about(instance) ++ counts ++ storage)
