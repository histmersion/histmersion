package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.Text
import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, Settings, SourceFetcher}
import com.histmersion.upstreams.europepmc.{EuropePmc, Hit}
import com.histmersion.upstreams.jats.Jats
import com.histmersion.upstreams.pmc.{PmcDataset, Record}
import java.util.Locale

final class PmcPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("pmc"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      search <- PmcPlugin.required(settings, PmcPlugin.europePmcKey)
      dataset <- PmcPlugin.required(settings, PmcPlugin.datasetKey)
      articles = PmcPlugin.Articles(
        new EuropePmc(EuropePmc.Base.of(search.plain), context.http),
        new PmcDataset(PmcDataset.Base.of(dataset.plain), context.http)
      )
      _ <- context.sourceFetchers.add(Registry.Id("pmc"), PmcPlugin.Pdfs(articles))
      _ <- context.sourceFetchers.add(Registry.Id("pmc-text"), PmcPlugin.FullTexts(articles))
    yield ()

object PmcPlugin:
  private def europePmcKey: Settings.Key = Settings.Key("acquire.europepmc.url")
  private def datasetKey: Settings.Key = Settings.Key("acquire.pmc-dataset.url")

  private def required(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Settings.Text] =
    settings.text(key).flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))))

  final class Articles(search: EuropePmc^, dataset: PmcDataset^):
    def hit(work: SourceFetcher.Work): Either[Plugin.Failure, Option[Hit]] =
      work.doi.fold(Right(None))(search.hit)

    def record(work: SourceFetcher.Work, hit: Option[Hit]): Either[Plugin.Failure, Option[Record]] =
      hit
        .flatMap(_.pmcid)
        .map(found => Record.Pmcid.of(found.plain))
        .orElse(work.pmcid.map(known => Record.Pmcid.of(known.plain.trim.toUpperCase(Locale.ROOT))))
        .fold(Right(None))(dataset.record)

    def copy(record: Record, copy: Record.Copy, kind: Kind, log: Log^): SourceFetcher.Fetched =
      dataset.download(copy) match
        case Left(failure)                                               => Downloads.failed(failure)
        case Right(download) if kind.shape(download.body) == Shape.Other =>
          log.info(Log.Line.of(s"${download.url.plain} is no ${kind.extension.plain} it names: no copy"))
          SourceFetcher.Fetched.Miss(
            SourceFetcher.Absence.NotHeld,
            Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
          )
        case Right(download) =>
          SourceFetcher.Fetched.Found(
            SourceFetcher.File(
              SourceFetcher.File.Source("pmc"),
              Some(SourceFetcher.File.Url.of(download.url.plain)),
              SourceFetcher.File.Bytes.of(download.body.plain),
              kind.extension,
              record.licence.map(licence => SourceFetcher.File.Licence.of(licence.plain))
            )
          )

  enum Kind derives CanEqual:
    case Pdf, JatsXml

    def extension: SourceFetcher.File.Extension = this match
      case Pdf     => SourceFetcher.File.Extension("pdf")
      case JatsXml => SourceFetcher.File.Extension("xml")

    def shape(body: Http.Answer.Body): Shape = this match
      case Pdf     => Shape.Expected
      case JatsXml =>
        Jats.of(Text.utf8(body.plain)).article match
          case Jats.Shape.Article => Shape.Expected
          case Jats.Shape.Other   => Shape.Other

  enum Shape derives CanEqual:
    case Expected, Other

  private def identified(work: SourceFetcher.Work)(answer: => SourceFetcher.Fetched): SourceFetcher.Fetched =
    if work.doi.isEmpty && work.pmcid.isEmpty then Downloads.noIdentifier(Plugin.Failure.Field("doi"))
    else answer

  private def notHeld: SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)

  final class Pdfs(articles: Articles^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      identified(work) {
        val looked = for
          hit <- articles.hit(work)
          record <- articles.record(work, hit)
        yield (hit, record)
        looked match
          case Left(failure)        => Downloads.failed(failure)
          case Right((hit, record)) =>
            record.flatMap(found => found.pdf.map(found -> _)) match
              case Some((found, pdf)) => articles.copy(found, pdf, Kind.Pdf, context.log)
              case None               => elsewhere(hit.toVector.flatMap(_.pdfs))
      }

    private def elsewhere(pdfs: Vector[Hit.Pdf]): SourceFetcher.Fetched =
      if pdfs.isEmpty then notHeld
      else
        SourceFetcher.Fetched.Elsewhere(
          pdfs.map(pdf =>
            SourceFetcher.Copy(
              SourceFetcher.File.Source("europepmc"),
              SourceFetcher.File.Url.of(pdf.plain),
              SourceFetcher.File.Extension("pdf"),
              None
            )
          )
        )

  final class FullTexts(articles: Articles^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      identified(work) {
        articles.hit(work).flatMap(articles.record(work, _)) match
          case Left(failure) => Downloads.failed(failure)
          case Right(record) =>
            record.flatMap(found => found.xml.map(found -> _)) match
              case None               => notHeld
              case Some((found, xml)) => articles.copy(found, xml, Kind.JatsXml, context.log)
      }
