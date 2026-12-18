package com.histmersion
package server.views

import api.data.diagnostics.AboutView
import api.data.storage.StorageReport
import api.settings.instance.About as Instance
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.diagnostics.{DiagnosticsService, Figure}
import util.data.storage.StorageControllers
import util.settings.instance.InstanceControllers

import scala.caps.SharedCapability

final class AboutControllers(
    instance: InstanceControllers,
    diagnostics: DiagnosticsService,
    storage: StorageControllers^
) extends SharedCapability:
  def about(data: Either[Problems, AboutControllers.Data]): AboutView.About =
    val counts = data.toOption.flatMap(_.counts.toOption)
    val uncounted = data.toOption
      .flatMap(_.counts.left.toOption)
      .map(_ => Instance.Problem("the corpus could not be counted"))
    AboutView.About.joined(
      instance = instance.about,
      counts = counts,
      storage = data.toOption.map(_.storage).getOrElse(storage.withheld),
      problems = uncounted.toVector
    )

  def data()(using Granted.SettingsRead): AboutControllers.Data =
    AboutControllers.Data(diagnostics.figures().map(AboutControllers.counted), storage.read())

object AboutControllers:
  final case class Data(counts: Either[Problems, AboutView.About.CorpusCounts], storage: StorageReport)

  def counted(figures: Vector[Figure]): AboutView.About.CorpusCounts =
    def of(noun: Figure.Noun): AboutView.About.CorpusCounts.Count =
      AboutView.About.CorpusCounts.Count.lift.carried(
        figures.filter(_.noun == noun).map(_.count).headOption.getOrElse(Figure.Count(0L))
      )
    AboutView.About.CorpusCounts(
      sources = of(Figure.Noun("sources")),
      findings = of(Figure.Noun("findings")),
      articles = of(Figure.Noun("articles")),
      events = of(Figure.Noun("events")),
      places = of(Figure.Noun("places")),
      periods = of(Figure.Noun("periods")),
      presets = of(Figure.Noun("presets"))
    )
