package com.histmersion
package util.plugins.guard

import domain.kernel.problem.{Problem as KernelProblem, Problems}
import kernel.boundary.faults.Faults
import plugin.api.{
  AiProvider,
  EventCatalogue,
  GazetteerSource,
  Http,
  Log,
  MediaCollection,
  Plugin,
  SecretVault,
  Settings,
  SiteTypeRefiner,
  SourceCollection,
  SourceFetcher,
  Year
}
import util.nonempty.NonEmptyVector
import util.plugins.{PluginSet, ProviderCalled, Staged}
import util.plugins.PluginGeneration.*
import util.runtime.RateGate

import java.time.{Clock, Duration, Year as CalendarYear}
import java.util.ServiceLoader

import scala.annotation.tailrec

final class Guarded(limit: Duration, val clock: Clock, journal: ProviderCalled.Journal):
  def present: Year = Year.of(CalendarYear.now(clock).getValue)

  def discover(loader: ClassLoader): Guarded.Discovered =
    val providers = ServiceLoader.load(classOf[Plugin], loader).iterator
    @tailrec def next(found: Vector[Guarded.Found], problems: Vector[KernelProblem]): Guarded.Discovered =
      val step =
        try Right(Option.when(providers.hasNext)(providers.next()))
        catch
          case Faults.Caught(fault)   => Left(PluginSet.Problem.Unloadable(fault))
          case Faults.Unlinked(fault) => Left(PluginSet.Problem.Unloadable(fault))
      step match
        case Left(problem)        => next(found, problems :+ problem)
        case Right(None)          => Guarded.Discovered(loader, found, problems)
        case Right(Some(service)) =>
          described(service) match
            case Right(info) => next(found :+ Guarded.Found(service, info, Guarded.ownership(service, info)), problems)
            case Left(refusals) => next(found, problems ++ refusals.toVector)
    next(Vector.empty, Vector.empty)

  def register(found: Guarded.Found, settings: Settings, context: Plugin.Context^): Either[Problems, Unit] =
    call(found.info.id).guarded(ProviderCalled.Operation.register)(found.plugin.register(settings, context))

  def resolve(
      vault: Staged.Contribution[SecretVault],
      reference: SecretVault.Reference
  ): Either[Problems, SecretVault.Revealed] =
    vault.lend([C^] =>
      (value: SecretVault^{C}) => call(vault.plugin).guarded(ProviderCalled.Operation.resolve)(value.resolve(reference))
    )

  def resolveAll(
      vault: Staged.Contribution[SecretVault],
      references: Vector[SecretVault.Reference]
  ): Vector[(SecretVault.Reference, Either[Problems, SecretVault.Revealed])] =
    val answered = vault.lend([C^] =>
      (value: SecretVault^{C}) =>
        call(vault.plugin).guarded(ProviderCalled.Operation.resolve)(Right(value.resolveAll(references)))
    )
    references.map(reference =>
      reference -> answered.flatMap(answers =>
        answers
          .collectFirst { case (asked, answer) if asked == reference => answer }
          .getOrElse(Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal)))
          .left
          .map(failure => NonEmptyVector.one(PluginCall.Problem.Failed(vault.plugin, failure)))
      )
    )

  def access(fetcher: Staged.Contribution[SourceFetcher]): Either[Problems, SourceFetcher.Access] =
    fetcher.lend([C^] =>
      (value: SourceFetcher^{C}) => call(fetcher.plugin).guarded(ProviderCalled.Operation.describe)(Right(value.access))
    )

  def collection(contribution: Staged.Contribution[SourceCollection]): CollectionCall =
    CollectionCall(contribution, call(contribution.plugin))

  def catalogue(contribution: Staged.Contribution[EventCatalogue]): CatalogueCall =
    CatalogueCall(contribution, call(contribution.plugin))

  def gazetteer(contribution: Staged.Contribution[GazetteerSource]): GazetteerCall =
    GazetteerCall(contribution, call(contribution.plugin))

  def media(contribution: Staged.Contribution[MediaCollection]): MediaCall =
    MediaCall(contribution, call(contribution.plugin))

  def ai(contribution: Staged.Contribution[AiProvider]): AiCall =
    AiCall(contribution, call(contribution.plugin))

  def mediaHttp[A](contribution: Staged.Contribution[MediaCollection], http: Http^)(
      use: Http^ => Either[Problems, A]
  ): Either[Problems, A] = media(contribution).paced(http, clock)(use)

  def refine(
      contribution: Staged.Contribution[SiteTypeRefiner],
      sites: Vector[SiteTypeRefiner.Site],
      http: Http^
  ): Either[Problems, Vector[SiteTypeRefiner.Result]] =
    contribution.lend([C^] =>
      (value: SiteTypeRefiner^{C}) =>
        call(contribution.plugin).guarded(ProviderCalled.Operation.fetch) {
          val validSites = sites.map(_.item).distinct.size == sites.size && sites.forall(site =>
            site.item.plain.matches("Q[1-9][0-9]*") && site.imported.forall(_.plain.matches("Q[1-9][0-9]*"))
          )
          if !validSites then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("sites")))
          else
            value.refine(sites, http).flatMap { results =>
              val asked = sites.map(_.item).toSet
              val valid =
                results.map(_.item).distinct.size == results.size && results
                  .forall(result => asked(result.item) && result.kind.forall(kind => kind.wire.plain.nonEmpty))
              Either.cond(
                valid,
                results,
                Plugin.Failure.Invalid(Plugin.Failure.Field("sites"))
              )
            }
        }
    )

  def refinementHttp[A](contribution: Staged.Contribution[SiteTypeRefiner], http: Http^)(
      use: Http^ => Either[Problems, A]
  ): Either[Problems, A] =
    contribution
      .lend([C^] =>
        (value: SiteTypeRefiner^{C}) =>
          call(contribution.plugin).guarded(ProviderCalled.Operation.describe) {
            val interval = value.requestIntervalMs
            Either
              .cond(interval.plain >= 0, interval, Plugin.Failure.Invalid(Plugin.Failure.Field("request-interval-ms")))
          }
      )
      .flatMap(interval => use(new PacedHttp(http, RateGate(clock, Duration.ofMillis(interval.plain.toLong)))))

  private def described(service: Plugin): Either[Problems, Plugin.Info] =
    call(Guarded.unidentified).guarded(ProviderCalled.Operation.describe)(Right(service.info))

  def completed(
      fetcher: Staged.Contribution[SourceFetcher],
      work: SourceFetcher.Work,
      context: SourceFetcher.Context^,
      download: HostDownload^
  ): Either[Problems, SourceFetcher.Fetched] =
    fetcher.lend([C^] =>
      (value: SourceFetcher^{C}) =>
        call(fetcher.plugin)
          .guarded(ProviderCalled.Operation.fetch)(Right(Guarded.checked(value.fetch(work, context), context)))
          .flatMap {
            case SourceFetcher.Fetched.AfterCopies(copies, fallback) =>
              download.fetch(copies, context.log) match
                case found @ SourceFetcher.Fetched.Found(_) => Right(found)
                case SourceFetcher.Fetched.Miss(_, _) | SourceFetcher.Fetched.Refused(_, _) |
                    SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _) =>
                  call(fetcher.plugin)
                    .guarded(ProviderCalled.Operation.fetch)(Right(Guarded.checked(fallback.fetch(context), context)))
                    .map {
                      case SourceFetcher.Fetched.AfterCopies(_, _) => Guarded.nestedFallback
                      case answer @ (SourceFetcher.Fetched.Found(_) | SourceFetcher.Fetched.Miss(_, _) |
                          SourceFetcher.Fetched.Refused(_, _) | SourceFetcher.Fetched.Elsewhere(_)) =>
                        download.settled(answer, context.log)
                    }
            case answer @ (SourceFetcher.Fetched.Found(_) | SourceFetcher.Fetched.Miss(_, _) |
                SourceFetcher.Fetched.Refused(_, _) | SourceFetcher.Fetched.Elsewhere(_)) =>
              Right(download.settled(answer, context.log))
          }
    )

  private def call(plugin: Plugin.Info.Id): PluginCall = PluginCall(plugin, limit, clock, journal)

object Guarded:
  enum Party derives CanEqual:
    case First, Third

  def firstParty(found: Found): Party =
    val provider = found.plugin.getClass
    val shipped = Vector(
      Plugin.Info.Id("arxiv") -> "com.histmersion.plugins.fetchers.ArxivPlugin",
      Plugin.Info.Id("archive-org") -> "com.histmersion.plugins.fetchers.ArchiveOrgPlugin",
      Plugin.Info.Id("pmc") -> "com.histmersion.plugins.fetchers.PmcPlugin",
      Plugin.Info.Id("oa-openalex") -> "com.histmersion.plugins.fetchers.OpenAlexPlugin",
      Plugin.Info.Id("oa-unpaywall") -> "com.histmersion.plugins.fetchers.UnpaywallPlugin",
      Plugin.Info.Id("oa-core") -> "com.histmersion.plugins.fetchers.CorePlugin",
      Plugin.Info.Id("oa-landing") -> "com.histmersion.plugins.fetchers.LandingPlugin",
      Plugin.Info.Id("calibre") -> "com.histmersion.plugins.calibre.Calibre$Plugin"
    ).exists((id, name) => id == found.info.id && provider.getName == name) &&
      provider.getClassLoader.eq(classOf[Plugin].getClassLoader)
    if shipped || ownership(found.plugin, found.info) == Staged.Ownership.Host then Party.First else Party.Third

  private def ownership(service: Plugin, info: Plugin.Info): Staged.Ownership =
    val provider = service.getClass
    val builtIn = Vector(
      Plugin.Info.Id("arxiv") -> "com.histmersion.plugins.fetchers.ArxivPlugin",
      Plugin.Info.Id("archive-org") -> "com.histmersion.plugins.fetchers.ArchiveOrgPlugin",
      Plugin.Info.Id("pmc") -> "com.histmersion.plugins.fetchers.PmcPlugin",
      Plugin.Info.Id("oa-openalex") -> "com.histmersion.plugins.fetchers.OpenAlexPlugin",
      Plugin.Info.Id("oa-unpaywall") -> "com.histmersion.plugins.fetchers.UnpaywallPlugin",
      Plugin.Info.Id("oa-core") -> "com.histmersion.plugins.fetchers.CorePlugin",
      Plugin.Info.Id("oa-landing") -> "com.histmersion.plugins.fetchers.LandingPlugin",
      Plugin.Info.Id("calibre") -> "com.histmersion.plugins.calibre.Calibre$Plugin",
      Plugin.Info.Id("gazetteer-awmc") -> "com.histmersion.plugins.gazetteers.ClassicalWorld",
      Plugin.Info.Id("gazetteer-chronontology") -> "com.histmersion.plugins.gazetteers.NamedPeriods",
      Plugin.Info.Id("gazetteer-cliopatria") -> "com.histmersion.plugins.gazetteers.PolityPolygons",
      Plugin.Info.Id("events-gvp") -> "com.histmersion.plugins.events.GvpPlugin",
      Plugin.Info.Id("events-noaa") -> "com.histmersion.plugins.events.NoaaPlugin",
      Plugin.Info.Id("events-wikidata") -> "com.histmersion.plugins.events.WikidataPlugin",
      Plugin.Info.Id("media-wikidata") -> "com.histmersion.plugins.media.WikidataMediaPlugin",
      Plugin.Info.Id("media-depicts") -> "com.histmersion.plugins.media.DepictsPlugin",
      Plugin.Info.Id("media-met") -> "com.histmersion.plugins.media.MetPlugin",
      Plugin.Info.Id("media-cleveland") -> "com.histmersion.plugins.media.ClevelandPlugin",
      Plugin.Info.Id("media-aic") -> "com.histmersion.plugins.media.AicPlugin",
      Plugin.Info.Id("media-loc") -> "com.histmersion.plugins.media.LocPlugin",
      Plugin.Info.Id("media-pleiades") -> "com.histmersion.plugins.media.PleiadesPlugin",
      Plugin.Info.Id("media-opencontext") -> "com.histmersion.plugins.media.OpenContextPlugin",
      Plugin.Info.Id("media-smithsonian") -> "com.histmersion.plugins.media.SmithsonianPlugin",
      Plugin.Info.Id("media-europeana") -> "com.histmersion.plugins.media.EuropeanaPlugin",
      Plugin.Info.Id("ai-anthropic") -> "com.histmersion.plugins.aihttp.AnthropicPlugin",
      Plugin.Info.Id("ai-openai") -> "com.histmersion.plugins.aihttp.OpenAiPlugin",
      Plugin.Info.Id("ai-local") -> "com.histmersion.plugins.aihttp.LocalPlugin",
      Plugin.Info.Id("ai-claude-code") -> "com.histmersion.plugins.aicli.ClaudeCodePlugin",
      Plugin.Info.Id("ai-codex") -> "com.histmersion.plugins.aicli.CodexPlugin",
      Plugin.Info.Id("ai-opencode") -> "com.histmersion.plugins.aicli.OpencodePlugin",
      Plugin.Info.Id("keepassxc") -> "com.histmersion.plugins.vaults.KeePassXc$Plugin",
      Plugin.Info.Id("1password") -> "com.histmersion.plugins.vaults.OnePassword$Plugin",
      Plugin.Info.Id("bitwarden") -> "com.histmersion.plugins.vaults.Bitwarden$Plugin"
    ).exists((id, name) => id == info.id && provider.getName == name)
    if builtIn && provider.getClassLoader.eq(classOf[Plugin].getClassLoader) then Staged.Ownership.Host
    else Staged.Ownership.External

  final case class Found(plugin: Plugin, info: Plugin.Info, ownership: Staged.Ownership = Staged.Ownership.External)

  final case class Discovered(loader: ClassLoader, found: Vector[Found], problems: Vector[KernelProblem])

  private def unidentified: Plugin.Info.Id = Plugin.Info.Id("unidentified")

  private def checked(
      fetched: SourceFetcher.Fetched^,
      context: SourceFetcher.Context^
  ): SourceFetcher.Fetched^{fetched} =
    fetched match
      case SourceFetcher.Fetched.Found(file)
          if file.extension.plain.equalsIgnoreCase("pdf") && !pdf(file.bytes.plain) =>
        context.log.info(Log.Line("its copy is named a PDF and is none: no copy"))
        SourceFetcher.Fetched.Miss(
          SourceFetcher.Absence.NotHeld,
          Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
        )
      case SourceFetcher.Fetched.Found(file)               => SourceFetcher.Fetched.Found(file)
      case SourceFetcher.Fetched.Miss(absence, failure)    => SourceFetcher.Fetched.Miss(absence, failure)
      case SourceFetcher.Fetched.Refused(refusal, reason)  => SourceFetcher.Fetched.Refused(refusal, reason)
      case SourceFetcher.Fetched.Elsewhere(copies)         => SourceFetcher.Fetched.Elsewhere(copies)
      case after @ SourceFetcher.Fetched.AfterCopies(_, _) => after

  private[guard] def nestedFallback: SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(
      SourceFetcher.Absence.Unanswered,
      Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal)
    )

  private[guard] def pdf(bytes: IArray[Byte]): Boolean =
    bytes.length > PdfProbe && (0 to PdfProbe - 4).exists(index =>
      bytes(index) == '%'.toByte && bytes(index + 1) == 'P'.toByte &&
        bytes(index + 2) == 'D'.toByte && bytes(index + 3) == 'F'.toByte
    )

  private def PdfProbe = 1024
