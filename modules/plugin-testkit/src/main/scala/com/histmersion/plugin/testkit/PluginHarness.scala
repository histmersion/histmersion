package com.histmersion
package plugin.testkit

import config.plugins.PluginsConfig
import domain.kernel.entity.IdSource
import domain.kernel.problem.{Problem, Problems}
import kernel.{Newtype, Secret}
import kernel.boundary.config.NewtypeConfig.given
import plugin.api.{
  AiFailure,
  AiRuntime,
  AiTurn,
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  GazetteerPlace,
  Http as ApiHttp,
  MediaCompleted,
  MediaEvent,
  MediaFound,
  MediaItem,
  MediaPlace,
  Plugin,
  Registry,
  SecretVault,
  Settings,
  SiteTypeRefiner,
  SourceFetcher,
  UpstreamBudget
}
import util.http.{Http, Method, Url}
import util.nonempty.NonEmptyVector
import util.plugins.{
  CopyLimit,
  FetchChain,
  FetchContext,
  FetchOrder,
  FetchOutcome,
  Grants,
  Keyring,
  PluginHost,
  PluginSet,
  ProviderCalled
}
import util.plugins.guard.{
  AiCall,
  CatalogueCall,
  CollectionCall,
  GazetteerCall,
  GrantedAiHttp,
  GrantedAiRun,
  GrantedHttp,
  GrantedProcesses,
  Guarded,
  HeldHomes,
  HostDownload,
  HostPacing,
  MediaCall,
  PluginLog
}
import util.process.Processes
import util.storage.{Files, Location, Root}

import hearth.kindlings.sconfigderivation.ConfigWriter
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.{ConfigException, ConfigFactory, ConfigUtil}

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.AtomicReference

/** One plugin loaded from the test's class path and registered as the server registers it: discovered through
  * `ServiceLoader`, its settings read over its defaults resource, its grants from its manifest, every call through the
  * host's guard. Lent to the function given to [[PluginHarness.run]], and only usable inside it.
  */
final class PluginHarness private (
    plugin: Plugin.Info.Id,
    set: PluginSet,
    lines: AtomicReference[Vector[LogLine]],
    wire: Wire,
    guarded: Guarded,
    download: HostDownload,
    budgets: UpstreamBudget.Lender,
    grants: Map[Plugin.Info.Id, Grants],
    blocks: Map[Plugin.Info.Id, Settings],
    site: PluginHarness.Site,
    paced: PluginHarness.Paced
):
  /** Whether the plugin registered, was disabled by its settings, or failed with the host's problems. */
  def status: PluginSet.Status = set.status(plugin).getOrElse(PluginSet.Status.Disabled)

  /** What the host noted while loading: settings no default names, plugins it could not load. */
  def notes: Vector[Problem] = set.notes

  /** Every line logged so far, by every plugin the harness loaded. */
  def log: Vector[LogLine] = lines.get()

  /** Every request that reached the wire so far, in order: a request the grants refused never does. */
  def requests: Vector[PluginHarness.Request] = wire.requests

  /** `reference` resolved by the secret vault the plugin registered as `vault`, as the server resolves a
    * `<vault>:<reference>` setting.
    */
  def resolve(vault: Registry.Id, reference: SecretVault.Reference): Either[Problems, Secret[SecretVault.Revealed]] =
    set.vaults.find(_.id == vault) match
      case Some(contribution) => guarded.resolve(contribution, reference).map(Secret(_))
      case None               => Left(NonEmptyVector.one(TestkitProblem.NoVault(vault)))

  /** Every reference asked of the secret vault the plugin registered as `vault` at once, as the server asks a vault
    * once per generation for all the references that name it; one answer per reference, in the order asked.
    */
  def resolveAll(
      vault: Registry.Id,
      references: Vector[SecretVault.Reference]
  ): Either[Problems, Vector[(SecretVault.Reference, Either[Problems, Secret[SecretVault.Revealed]])]] =
    set.vaults.find(_.id == vault) match
      case Some(contribution) =>
        Right(
          guarded.resolveAll(contribution, references).map((reference, answer) => reference -> answer.map(Secret(_)))
        )
      case None => Left(NonEmptyVector.one(TestkitProblem.NoVault(vault)))

  /** One fetch of `work` by the source fetcher the plugin registered as `fetcher`, through the host's guard as the
    * server's acquisition chain makes it; its log lines join [[log]].
    */
  def fetch(fetcher: Registry.Id, work: SourceFetcher.Work): Either[Problems, SourceFetcher.Fetched] =
    set.fetchers.find(_.id == fetcher) match
      case Some(contribution) =>
        val log = PluginLog(contribution.plugin, PluginHarness.sink(lines))
        guarded.completed(
          contribution,
          work,
          FetchContext(log, budgets, set.registered.toSet, pages = download),
          download
        )
      case None => Left(NonEmptyVector.one(TestkitProblem.NoFetcher(fetcher)))

  def collection(id: Registry.Id): Either[Problems, CollectionCall] =
    set.collections.find(_.id == id) match
      case Some(contribution) => Right(guarded.collection(contribution))
      case None               => Left(NonEmptyVector.one(TestkitProblem.NoCollection(id)))

  def catalogue(id: Registry.Id): Either[Problems, CatalogueCall] =
    set.catalogues.find(_.id == id).map(guarded.catalogue).toRight(NonEmptyVector.one(TestkitProblem.NoCatalogue(id)))

  def gazetteer(id: Registry.Id): Either[Problems, GazetteerCall] =
    set.gazetteers.find(_.id == id).map(guarded.gazetteer).toRight(NonEmptyVector.one(TestkitProblem.NoGazetteer(id)))

  def media(id: Registry.Id): Either[Problems, MediaCall] =
    set.media.find(_.id == id).map(guarded.media).toRight(NonEmptyVector.one(TestkitProblem.NoMedia(id)))

  def searchMedia(id: Registry.Id, place: MediaPlace): Either[Problems, Vector[Either[Plugin.Failure, MediaItem]]] =
    set.media.find(_.id == id) match
      case Some(contribution) =>
        val call = guarded.media(contribution)
        call.check.flatMap(_ =>
          guarded.mediaHttp(contribution, client(contribution.plugin))(http => call.search(place, http))
        )
      case None => Left(NonEmptyVector.one(TestkitProblem.NoMedia(id)))

  def mediaTargets(
      id: Registry.Id,
      places: Vector[MediaPlace],
      events: Vector[MediaEvent]
  ): Either[Problems, MediaFound] =
    set.media.find(_.id == id) match
      case Some(contribution) =>
        val call = guarded.media(contribution)
        call.check.flatMap(_ =>
          guarded.mediaHttp(contribution, client(contribution.plugin))(http => call.searchTargets(places, events, http))
        )
      case None => Left(NonEmptyVector.one(TestkitProblem.NoMedia(id)))

  def completeMedia(id: Registry.Id, items: Vector[MediaItem]): Either[Problems, MediaCompleted] =
    set.media.find(_.id == id) match
      case Some(contribution) =>
        val call = guarded.media(contribution)
        call.check.flatMap(_ =>
          guarded.mediaHttp(contribution, client(contribution.plugin))(http => call.completeAll(items, http))
        )
      case None => Left(NonEmptyVector.one(TestkitProblem.NoMedia(id)))

  def readCatalogue(
      id: Registry.Id,
      part: EventCatalogue.ReadPart,
      query: CatalogueQuery
  ): Either[Problems, CataloguePage] =
    set.catalogues.find(_.id == id) match
      case Some(contribution) => guarded.catalogue(contribution).read(part, query, client(contribution.plugin))
      case None               => Left(NonEmptyVector.one(TestkitProblem.NoCatalogue(id)))

  def fetchGazetteer(id: Registry.Id): Either[Problems, Vector[GazetteerPlace]] =
    set.gazetteers.find(_.id == id) match
      case Some(contribution) => guarded.gazetteer(contribution).fetch(client(contribution.plugin))
      case None               => Left(NonEmptyVector.one(TestkitProblem.NoGazetteer(id)))

  def readCatalogue(id: Registry.Id, query: CatalogueQuery): CatalogueReport =
    val beforeLog = log.size
    val beforeRequests = requests.size
    val report = set.catalogues.find(_.id == id) match
      case Some(contribution) =>
        guarded.catalogue(contribution).imported(query, client(contribution.plugin), guarded.present)
      case None =>
        CatalogueCall.Report(
          Vector.empty,
          Vector.empty,
          Vector.empty,
          Vector.empty,
          Vector.empty,
          Some(NonEmptyVector.one(TestkitProblem.NoCatalogue(id)))
        )
    CatalogueReport(
      report.parts,
      report.pages,
      report.accepted,
      report.refused,
      report.leftOut,
      report.failure,
      log.drop(beforeLog),
      requests.drop(beforeRequests)
    )

  def readGazetteer(id: Registry.Id): GazetteerReport =
    val beforeLog = log.size
    val beforeRequests = requests.size
    val report = set.gazetteers.find(_.id == id) match
      case Some(contribution) => guarded.gazetteer(contribution).read(client(contribution.plugin))
      case None               =>
        GazetteerCall.Report(Vector.empty, Vector.empty, Some(NonEmptyVector.one(TestkitProblem.NoGazetteer(id))))
    GazetteerReport(report.accepted, report.refused, report.failure, log.drop(beforeLog), requests.drop(beforeRequests))

  /** The AI provider the plugin registered as `provider`, through the host's guard. */
  def ai(provider: Registry.Id): Either[Problems, AiCall] =
    set.ai.find(_.id == provider).map(guarded.ai).toRight(NonEmptyVector.one(TestkitProblem.NoAi(provider)))

  /** One model call of the AI provider the plugin registered as `provider`, as the server's loop makes it: through the
    * host's guard, with the host's client limited to the plugin's granted endpoints and its credentials filled in as
    * the request leaves. Its request joins [[requests]].
    */
  def turn(provider: Registry.Id, request: AiTurn.Request): Either[Problems, Either[AiFailure, AiTurn]] =
    set.ai.find(_.id == provider) match
      case Some(contribution) =>
        val keyring = Keyring(contribution.plugin)
        keyring.settle(set)
        val http = GrantedAiHttp(
          grants.getOrElse(contribution.plugin, Grants.none),
          blocks.getOrElse(contribution.plugin, PluginHarness.unset),
          keyring,
          wire.outbound
        )
        guarded.ai(contribution).turn(request, http)
      case None => Left(NonEmptyVector.one(TestkitProblem.NoAi(provider)))

  /** One step of the command-line runtime the plugin registered as `provider`, as the server runs it: through the
    * host's guard, in a scratch folder of its own deleted afterwards, running the program its `commands` setting names
    * through the site's processes, with the given runtime trees, home and bounds.
    */
  def step(
      provider: Registry.Id,
      request: AiRuntime.Step,
      runtimes: PluginHarness.Runtimes
  ): Either[Problems, Either[AiFailure, AiRuntime.Ran]] =
    set.ai.find(_.id == provider) match
      case Some(contribution) =>
        val trees = runtimes.trees
          .flatMap(root => Files.existing(Location.AgentHomes, root).toOption)
          .getOrElse(Files.inMemory(Location.AgentHomes))
        GrantedAiRun
          .lent(
            grants.getOrElse(contribution.plugin, Grants.none),
            blocks.getOrElse(contribution.plugin, PluginHarness.unset),
            site.processes,
            trees,
            runtimes.home,
            runtimes.bounds,
            HeldHomes.none
          )(run => guarded.ai(contribution).step(request, run))
          .flatten
      case None => Left(NonEmptyVector.one(TestkitProblem.NoAi(provider)))

  /** One read of the plan behind the command-line runtime the plugin registered as `provider`, as the server takes it
    * for a plan pool: through the host's guard, in a scratch folder of its own deleted afterwards, running the program
    * its `commands` setting names through the site's processes. The guard refuses a window with no limit or kind, or a
    * used percent that is negative or not a number.
    */
  def plan(
      provider: Registry.Id,
      request: AiRuntime.Plan.Request,
      runtimes: PluginHarness.Runtimes
  ): Either[Problems, Either[AiFailure, AiRuntime.Plan]] =
    set.ai.find(_.id == provider) match
      case Some(contribution) =>
        val trees = runtimes.trees
          .flatMap(root => Files.existing(Location.AgentHomes, root).toOption)
          .getOrElse(Files.inMemory(Location.AgentHomes))
        GrantedAiRun
          .lent(
            grants.getOrElse(contribution.plugin, Grants.none),
            blocks.getOrElse(contribution.plugin, PluginHarness.unset),
            site.processes,
            trees,
            runtimes.home,
            runtimes.bounds,
            HeldHomes.none
          )(run => guarded.ai(contribution).plan(request, run))
          .flatten
      case None => Left(NonEmptyVector.one(TestkitProblem.NoAi(provider)))

  /** The login check of the command-line runtime the plugin registered as `provider`, as the server asks it before a
    * plan read: through the host's guard, in a scratch folder of its own deleted afterwards, running the program its
    * `commands` setting names through the site's processes, or looking a file of its home up.
    */
  def login(
      provider: Registry.Id,
      request: AiRuntime.Login.Request,
      runtimes: PluginHarness.Runtimes
  ): Either[Problems, Either[AiFailure, AiRuntime.Login]] =
    set.ai.find(_.id == provider) match
      case Some(contribution) =>
        val trees = runtimes.trees
          .flatMap(root => Files.existing(Location.AgentHomes, root).toOption)
          .getOrElse(Files.inMemory(Location.AgentHomes))
        GrantedAiRun
          .lent(
            grants.getOrElse(contribution.plugin, Grants.none),
            blocks.getOrElse(contribution.plugin, PluginHarness.unset),
            site.processes,
            trees,
            runtimes.home,
            runtimes.bounds,
            HeldHomes.none
          )(run => guarded.ai(contribution).login(request, run))
          .flatten
      case None => Left(NonEmptyVector.one(TestkitProblem.NoAi(provider)))

  private def client(owner: Plugin.Info.Id): ApiHttp =
    val keyring = Keyring(owner)
    keyring.settle(set)
    GrantedHttp(grants.getOrElse(owner, Grants.none), keyring, wire.outbound, settings = blocks.get(owner))

  def refineSites(
      id: Registry.Id,
      sites: Vector[SiteTypeRefiner.Site]
  ): Either[Problems, Vector[SiteTypeRefiner.Result]] =
    set.refiners.find(_.id == id) match
      case Some(contribution) =>
        guarded
          .refinementHttp(contribution, client(contribution.plugin))(http => guarded.refine(contribution, sites, http))
      case None => Left(NonEmptyVector.one(TestkitProblem.NoRefiner(id)))

  /** The host's acquisition chain over the registered fetchers, `order` first, on the legal-only path: an
    * `Unauthorised` fetcher is withheld, as for every agent and every ingest asked to stay legal.
    */
  def acquire(order: Vector[Registry.Id], work: SourceFetcher.Work): FetchOutcome =
    acquire(order, work, FetchOrder.Path.LegalOnly, FetchOrder.Unauthorised.Withheld)

  /** The whole chain as the server runs it for an ingest: `path` says whether the request allows more than the legal
    * path, `unauthorised` whether the person allowed unauthorised fetchers (`histmersion.acquire.allow-unauthorised`);
    * an `Unauthorised` fetcher is asked only when both do.
    */
  def acquire(
      order: Vector[Registry.Id],
      work: SourceFetcher.Work,
      path: FetchOrder.Path,
      unauthorised: FetchOrder.Unauthorised
  ): FetchOutcome =
    FetchChain(guarded, PluginHarness.sink(lines), download, budgets, set.registered.toSet).fetch(
      FetchOrder.of(set.fetchers, order),
      work,
      path,
      unauthorised
    )

  /** Every wait the host's pacing made for the plugins so far, in order. With the default virtual pacing nothing
    * sleeps: the pacing's own clock moves on by each wait.
    */
  def waits: Vector[Duration] = paced.waits

object PluginHarness:
  /** Loads `plugin` with `settings`, lends the harness to `use` and answers what it returned. `Left` when the plugin is
    * not on the class path, its settings are not HOCON, a recording cannot be read or written, or a replay was asked
    * for something not recorded ([[TestkitProblem.Unrecorded]]); a plugin that does not register is a [[status]], not a
    * `Left`. Live and recording modes open util.http's client for the length of the call and close it after.
    */
  def run[A](plugin: Plugin.Info.Id, settings: Block, mode: HttpMode, site: Site)(
      use: PluginHarness => A
  ): Either[Problems, A] =
    mode match
      case HttpMode.Live(client) => Http.open(client)(loaded(plugin, settings, site, Wire.live(summon[Http]))(use))
      case HttpMode.Record(directory, client) =>
        for
          recordings <- Recordings.mounted(directory)
          _ <- recordings.cleared
          answer <- Http.open(client)(loaded(plugin, settings, site, Wire.recording(summon[Http], recordings))(use))
        yield answer
      case HttpMode.Replay(directory) =>
        for
          recordings <- Recordings.existing(directory)
          entries <- recordings.all
          answer <- loaded(plugin, settings, site, Wire.replaying(entries))(use)
        yield answer
      case HttpMode.Stub(answers) => loaded(plugin, settings, site, Wire.stubbed(answers))(use)

  /** The plugin's settings block as `histmersion.conf` holds it under `histmersion.plugins.<id>`, HOCON (`greeting =
    * "world"`); `enabled = true` unless the block says otherwise.
    */
  type Block = Block.T
  object Block extends Newtype[String, Pure]:
    extension (block: Block) private[PluginHarness] def text: String = unwrap(block)

  /** The server's own settings, as `histmersion.conf` holds them (`histmersion.acquire.arxiv.url = "…"`), HOCON. Only a
    * first-party plugin reads any of them (the host's paths it is given), so a plugin author's test passes
    * [[Host.none]].
    */
  type Host = Host.T
  object Host extends Newtype[String, Pure]:
    def of(text: String): Host = carry(text)

    def none: Host = Host("")
    extension (host: Host) private[PluginHarness] def text: String = unwrap(host)

  /** What the host takes from its server: the environment `env:` references and `${?VAR}` defaults read, the clock of
    * the guard's budget, the budget of one call into the plugin, the class loader plugins are discovered in, the
    * server's own settings, and the largest copy, in bytes, the host downloads for a fetcher that answers `Elsewhere`
    * (the server's `histmersion.acquire.download.max-bytes`), and the upstream budgets it lends fetchers. Tests may
    * supply controlled budgets; an absent upstream refuses every reservation, as on the host. `pacing` is the clock
    * behind the plugins' `Plugin.Context.pacing`: virtual by default, starting at zero, so a paced plugin's test never
    * sleeps; a test that records from a live upstream passes `HostPacing.Clock.live` to keep the upstream's crawl
    * delay. `launches` bounds what a plugin's own command settings start (`Processes.launch`, the server's
    * `histmersion.plugin-host.launches`); without it every launch is `Broken(Ungranted)`, as on a host that sets none.
    */
  final case class Site(
      environment: Map[String, String],
      clock: Clock,
      budget: Duration,
      loader: ClassLoader,
      host: Host,
      largest: CopyLimit,
      budgets: UpstreamBudget.Lender = UpstreamBudget.Lender.withheld,
      processes: Processes = Processes.launching(Map.empty),
      pacing: HostPacing.Clock = HostPacing.Virtual(0L),
      launches: Option[GrantedProcesses.Bounds] = None
  )

  final private class Paced(clock: HostPacing.Clock) extends HostPacing.Clock:
    private val waited: AtomicReference[Vector[Duration]] = AtomicReference(Vector.empty)
    def now: Long = clock.now
    def waitFor(milliseconds: Long): Unit =
      val _ = waited.updateAndGet(_ :+ Duration.ofMillis(milliseconds))
      clock.waitFor(milliseconds)
    def waits: Vector[Duration] = waited.get()

  /** Where a command-line AI runtime's step runs: the generated runtime trees, if any, the server user's home a `~`
    * setting means, and the host's bounds on what its program writes (`histmersion.plugin-host.runtimes`).
    */
  final case class Runtimes(trees: Option[Root], home: Root, bounds: GrantedAiRun.Bounds)

  /** A request as it reached the wire. */
  final case class Request(method: Method, url: Url) derives CanEqual

  private def loaded[A](plugin: Plugin.Info.Id, settings: Block, site: Site, wire: Wire)(
      use: PluginHarness => A
  ): Either[Problems, A] =
    val lines = AtomicReference(Vector.empty[LogLine])
    val paced = Paced(site.pacing)
    val guarded = Guarded(site.budget, site.clock, ProviderCalled.Journal.none)
    val discovered = guarded.discover(site.loader)
    for
      _ <- Either.cond(
        discovered.found.exists(_.info.id == plugin),
        (),
        NonEmptyVector.one[Problem](TestkitProblem.Missing(plugin))
      )
      configuration <- configured(plugin, settings, site)
      grants = discovered.found
        .map(found => found.info.id -> configuration.grants(found.info, site.loader).getOrElse(Grants.none))
        .toMap
      blocks = discovered.found
        .flatMap(found => configuration.block(found.info, site.loader).toOption.map(found.info.id -> _.settings))
        .toMap
      host = PluginHost(
        guarded,
        PluginLog(_, sink(lines)),
        wire.outbound,
        site.processes,
        IdSource.counting(site.clock.instant()),
        Some(paced),
        site.launches
      )
      set = host.generation(discovered, configuration, PluginSet.empty, PluginSet.Rebuild.Everything)
      answer = use(
        PluginHarness(
          plugin,
          set,
          lines,
          wire,
          guarded,
          HostDownload(wire.outbound, site.largest),
          site.budgets,
          grants,
          blocks,
          site,
          paced
        )
      )
      _ <- wire.problems.toLeft(())
    yield answer

  private def configured(plugin: Plugin.Info.Id, settings: Block, site: Site): Either[Problems, PluginsConfig] =
    try
      val block = ConfigFactory.parseString(s"enabled = true\n${settings.text}")
      val id = ConfigWriter[Plugin.Info.Id].to(plugin).unwrapped.toString
      val root = ConfigFactory
        .parseString(site.host.text)
        .withValue(ConfigUtil.joinPath("histmersion", "plugins", id), block.root)
      Right(PluginsConfig.approving(root, site.environment))
    catch case _: ConfigException => Left(NonEmptyVector.one(TestkitProblem.Unparsed(plugin)))

  private def unset: Settings = new Settings:
    def text(key: Settings.Key) = Right(None)
    def texts(key: Settings.Key) = Right(Vector.empty)
    def number(key: Settings.Key) = Right(None)
    def flag(key: Settings.Key) = Right(None)
    def credential(key: Settings.Key) = Right(None)
    def entries(key: Settings.Key) = Right(Vector.empty)

  private def sink(lines: AtomicReference[Vector[LogLine]]): PluginLog.Sink = new PluginLog.Sink:
    def written(level: PluginLog.Level, text: PluginLog.Text): Unit =
      val _ = lines.updateAndGet(_ :+ LogLine(level, text))
