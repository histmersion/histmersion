package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.{Plugin, Registry, Settings, SourceFetcher}
import com.histmersion.upstreams.openalex.OpenAlex

final class OpenAlexPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("oa-openalex"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      read <- settings.text(OpenAlexPlugin.urlKey)
      base <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.openalex.url")))
      contact <- settings.text(OpenAlexPlugin.contactKey)
      openAlex = OpenAlex(
        OpenAlex.Base.of(base.plain),
        contact.map(_.plain.trim).filter(_.nonEmpty).map(OpenAlex.Contact.of),
        context.http
      )
      _ <- context.sourceFetchers.add(Registry.Id("openalex"), OpenAlexPlugin.Locations(openAlex))
    yield ()

object OpenAlexPlugin:
  private def urlKey: Settings.Key = Settings.Key("acquire.openalex.url")
  private def contactKey: Settings.Key = Settings.Key("acquire.contact-email")

  final class Locations(openAlex: OpenAlex^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      work.doi match
        case None      => Downloads.noIdentifier(Plugin.Failure.Field("doi"))
        case Some(doi) =>
          openAlex.locations(doi, context.memo) match
            case Left(failure)    => Downloads.failed(failure)
            case Right(locations) =>
              Downloads.elsewhere(
                SourceFetcher.File.Source("openalex"),
                locations.map(location =>
                  SourceFetcher.File.Url.of(location.pdf.plain) ->
                    location.licence.map(licence => SourceFetcher.File.Licence.of(licence.plain))
                )
              )
