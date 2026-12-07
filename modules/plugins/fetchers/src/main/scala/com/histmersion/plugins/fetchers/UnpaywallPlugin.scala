package com.histmersion.plugins.fetchers

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.{Plugin, Registry, Settings, SourceFetcher}
import com.histmersion.upstreams.unpaywall.Unpaywall

final class UnpaywallPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("oa-unpaywall"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      read <- settings.text(UnpaywallPlugin.urlKey)
      base <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.unpaywall.url")))
      own <- settings.text(UnpaywallPlugin.ownContactKey)
      shared <- settings.text(UnpaywallPlugin.sharedContactKey)
      contact = own.orElse(shared).map(_.plain.trim).filter(_.nonEmpty).map(Unpaywall.Contact.of)
      unpaywall = contact.map(address => Unpaywall(Unpaywall.Base.of(base.plain), address, context.http))
      _ <- context.sourceFetchers.add(Registry.Id("unpaywall"), UnpaywallPlugin.Locations(unpaywall))
    yield ()

object UnpaywallPlugin:
  private def urlKey: Settings.Key = Settings.Key("acquire.unpaywall.url")
  private def ownContactKey: Settings.Key = Settings.Key("contact-email")
  private def sharedContactKey: Settings.Key = Settings.Key("acquire.contact-email")

  final class Locations(unpaywall: Option[Unpaywall^]) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      (work.doi, unpaywall) match
        case (None, _)       => Downloads.noIdentifier(Plugin.Failure.Field("doi"))
        case (Some(_), None) =>
          SourceFetcher.Fetched.Miss(
            SourceFetcher.Absence.Unconfigured,
            Plugin.Failure.Invalid(Plugin.Failure.Field("contact-email"))
          )
        case (Some(doi), Some(asked)) =>
          asked.locations(doi, context.memo) match
            case Left(failure)    => Downloads.failed(failure)
            case Right(locations) =>
              Downloads.elsewhere(
                SourceFetcher.File.Source("unpaywall"),
                locations.map(location =>
                  SourceFetcher.File.Url.of(location.pdf.plain) ->
                    location.licence.map(licence => SourceFetcher.File.Licence.of(licence.plain))
                )
              )
