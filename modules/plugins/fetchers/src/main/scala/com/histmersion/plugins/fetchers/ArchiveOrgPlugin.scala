package com.histmersion
package plugins.fetchers

import plugin.api.{Plugin, Registry, Settings, SourceFetcher}
import upstreams.archiveorg.{ArchiveOrg, Item}

import scala.language.experimental.captureChecking

final class ArchiveOrgPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("archive-org"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      url <- settings.text(ArchiveOrgPlugin.urlKey)
      base <- url.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("acquire.archive-org.url")))
      read <- settings.number(ArchiveOrgPlugin.smallestKey)
      smallest <- read.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("smallest-copy")))
      archive = new ArchiveOrg(ArchiveOrg.Base.of(base.plain), ArchiveOrg.Size.of(smallest.plain), context.http)
      _ <- context.sourceFetchers.add(Registry.Id("archive-org"), ArchiveOrgPlugin.Copies(archive))
      _ <- context.sourceCollections.add(Registry.Id("archive-org"), ArchiveOrgCollection(archive))
    yield ()

object ArchiveOrgPlugin:
  private def urlKey: Settings.Key = Settings.Key("acquire.archive-org.url")
  private def smallestKey: Settings.Key = Settings.Key("smallest-copy")

  final class Copies(archive: ArchiveOrg^) extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      work.archive match
        case None     => Downloads.noIdentifier(Plugin.Failure.Field("archive"))
        case Some(id) => held(Item.Identifier.of(id.plain))

    private def held(identifier: Item.Identifier): SourceFetcher.Fetched =
      archive.item(identifier) match
        case Left(failure)                                         => Downloads.failed(failure)
        case Right(item) if item.access == Item.Access.LendingOnly =>
          SourceFetcher.Fetched.Refused(
            SourceFetcher.Refusal.LendingOnly,
            Plugin.Failure.Refused(Plugin.Failure.Reason("lending-only"))
          )
        case Right(item) =>
          item.preferred match
            case None       => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
            case Some(file) =>
              archive.download(identifier, file) match
                case Left(failure)   => Downloads.failed(failure)
                case Right(download) =>
                  SourceFetcher.Fetched.Found(
                    SourceFetcher.File(
                      SourceFetcher.File.Source("archive_org"),
                      Some(SourceFetcher.File.Url.of(download.url.plain)),
                      SourceFetcher.File.Bytes.of(download.body.plain),
                      SourceFetcher.File.Extension.of(file.extension.plain),
                      None
                    )
                  )
