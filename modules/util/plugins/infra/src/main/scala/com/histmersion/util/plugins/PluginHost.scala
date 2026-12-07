package com.histmersion.util.plugins

import com.histmersion.domain.kernel.problem.{Problem as KernelProblem, Problems}
import com.histmersion.kernel.Secret
import com.histmersion.plugin.api.{
  Credential,
  EventCatalogue,
  GazetteerSource,
  Log,
  Plugin,
  Registry,
  SecretVault,
  Settings,
  SourceCollection,
  SourceFetcher
}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.http.Http as Outbound
import com.histmersion.util.plugins.guard.{GrantedFiles, GrantedHttp, GrantedProcesses, Guarded}
import com.histmersion.util.process.Processes as Launcher
import scala.annotation.tailrec

final class PluginHost(guarded: Guarded, logs: Plugin.Info.Id => Log, outbound: Outbound, launcher: Launcher):
  def generation(
      discovered: Guarded.Discovered,
      configuration: PluginSet.Configuration,
      previous: PluginSet,
      rebuild: PluginSet.Rebuild
  ): PluginSet =
    val ordered = configuration.order
    val lineup = Lineup.of(discovered.found.map(_.info), ordered.getOrElse(Vector.empty), Plugin.Spi.current)
    val admitted = lineup.admitted.flatMap(info => discovered.found.find(_.info == info))
    val notes = discovered.problems ++ ordered.left.toOption.toVector.flatMap(_.toVector) ++ lineup.problems
    val refused = lineup.problems.collect(PluginHost.refusedEntry(discovered))
    val registered =
      admit(admitted.toList, discovered.loader, configuration, previous, rebuild, PluginHost.Progress.start)
    val set = resolved(registered, refused, notes)
    registered.keyrings.foreach(_.settle(set))
    set

  @tailrec private def admit(
      waiting: List[Guarded.Found],
      loader: ClassLoader,
      configuration: PluginSet.Configuration,
      previous: PluginSet,
      rebuild: PluginSet.Rebuild,
      progress: PluginHost.Progress
  ): PluginHost.Progress =
    waiting match
      case Nil            => progress
      case found :: later =>
        val advanced = configuration.block(found.info, loader) match
          case Left(problems) => progress.entered(found.info, PluginSet.Status.Failed(problems))
          case Right(block)   =>
            NonEmptyVector.from(block.unknown.map(PluginSet.Problem.UnknownSetting(found.info.id, _))) match
              case Some(unknown) => progress.entered(found.info, PluginSet.Status.Failed(unknown))
              case None          =>
                block.enabled match
                  case Left(problems) => progress.entered(found.info, PluginSet.Status.Failed(problems))
                  case Right(false)   => progress.entered(found.info, PluginSet.Status.Disabled)
                  case Right(true) if rebuild.keeps(found.info.id, previous) => progress.carried(found.info, previous)
                  case Right(true) => registered(found, block, configuration.grants(found.info, loader), progress)
        admit(later, loader, configuration, previous, rebuild, advanced)

  private def registered(
      found: Guarded.Found,
      block: PluginSet.Block,
      grants: Either[Problems, Grants],
      progress: PluginHost.Progress
  ): PluginHost.Progress =
    val keyring = Keyring(found.info.id)
    val outcome =
      for
        granted <- grants
        context = PluginContext(
          logs(found.info.id),
          GrantedHttp(granted, keyring, outbound),
          GrantedFiles(granted, block.settings),
          GrantedProcesses(granted, launcher),
          found.info.id,
          granted,
          progress.vaults.map(_.id).toSet,
          progress.fetchers.map(_.id).toSet,
          progress.collections.map(_.id).toSet,
          progress.catalogues.map(_.id).toSet,
          progress.gazetteers.map(_.id).toSet
        )
        _ <- context.lend(lent => guarded.register(found, block.settings, lent))
        asked <- block.asked
      yield (
        asked,
        PluginHost.Added(
          context.secretVaults.staged,
          context.sourceFetchers.staged,
          context.sourceCollections.staged,
          context.eventCatalogues.staged,
          context.gazetteerSources.staged
        )
      )
    outcome match
      case Left(problems)        => progress.entered(found.info, PluginSet.Status.Failed(problems))
      case Right((asked, added)) =>
        progress.added(found.info, added, asked, keyring)

  private def resolved(
      progress: PluginHost.Progress,
      refused: Vector[PluginSet.Entry],
      notes: Vector[KernelProblem]
  ): PluginSet =
    val outcomes = progress.asked.map((plugin, asked) => plugin -> credentials(plugin, asked, progress.vaults))
    val failed = outcomes.collect { case (plugin, Left(problems)) => plugin -> problems }.toMap
    val held = outcomes.collect { case (_, Right(found)) => found }.foldLeft(progress.credentials)(_ ++ _)
    PluginSet(
      plugins = (progress.entries ++ refused).map(entry =>
        failed
          .get(entry.info.id)
          .fold(entry)(problems => PluginSet.Entry(entry.info, PluginSet.Status.Failed(problems)))
      ),
      vaults = progress.vaults.filterNot(contribution => failed.contains(contribution.plugin)),
      fetchers = progress.fetchers.filterNot(contribution => failed.contains(contribution.plugin)),
      credentials = held.filterNot((key, _) => failed.contains(key.plugin)),
      collections = progress.collections.filterNot(contribution => failed.contains(contribution.plugin)),
      catalogues = progress.catalogues.filterNot(contribution => failed.contains(contribution.plugin)),
      gazetteers = progress.gazetteers.filterNot(contribution => failed.contains(contribution.plugin)),
      notes = notes ++ progress.notes
    )

  private def credentials(
      plugin: Plugin.Info.Id,
      asked: Map[Credential.Setting, PluginSet.Reference],
      vaults: Vector[Staged.Contribution[SecretVault]]
  ): Either[Problems, Map[PluginSet.Held, Secret[SecretVault.Revealed]]] =
    val answers = asked.toVector.map((setting, reference) =>
      PluginSet.Held(plugin, setting) -> revealed(plugin, setting, reference, vaults)
    )
    NonEmptyVector.from(answers.flatMap(_._2.left.toOption.toVector.flatMap(_.toVector))) match
      case Some(problems) => Left(problems)
      case None           => Right(answers.collect { case (held, Right(secret)) => held -> secret }.toMap)

  private def revealed(
      plugin: Plugin.Info.Id,
      setting: Credential.Setting,
      reference: PluginSet.Reference,
      vaults: Vector[Staged.Contribution[SecretVault]]
  ): Either[Problems, Secret[SecretVault.Revealed]] =
    reference match
      case PluginSet.Reference.Revealed(secret)     => Right(secret)
      case PluginSet.Reference.Vault(name, inVault) =>
        vaults.find(_.id == name) match
          case Some(vault) => guarded.resolve(vault, inVault).map(Secret(_))
          case None        =>
            Left(NonEmptyVector.one(PluginSet.Problem.NoVault(plugin, Settings.Key.lift.rewrapped(setting), name)))

object PluginHost:
  private def refusedEntry(discovered: Guarded.Discovered): PartialFunction[PluginSet.Problem, PluginSet.Entry] =
    Function.unlift(problem => refusal(problem).flatMap(plugin => entry(discovered, plugin, problem)))

  private def refusal(problem: PluginSet.Problem): Option[Plugin.Info.Id] = problem match
    case PluginSet.Problem.Duplicate(plugin)      => Some(plugin)
    case PluginSet.Problem.OtherSpi(plugin, _, _) => Some(plugin)
    case PluginSet.Problem.Misnamed(plugin)       => Some(plugin)
    case PluginSet.Problem.Reserved(plugin)       => Some(plugin)
    case PluginSet.Problem.Unloadable(_) | PluginSet.Problem.NotInstalled(_) | PluginSet.Problem.UnknownSetting(_, _) |
        PluginSet.Problem.Unreadable(_, _) | PluginSet.Problem.NoReference(_, _) | PluginSet.Problem.Unset(_, _, _) |
        PluginSet.Problem.NoVault(_, _, _) | PluginSet.Problem.UnreadableOrder |
        PluginSet.Problem.UnreadableDefaults(_) | PluginSet.Problem.UnreadableGrants(_) =>
      None

  private def entry(
      discovered: Guarded.Discovered,
      plugin: Plugin.Info.Id,
      problem: PluginSet.Problem
  ): Option[PluginSet.Entry] =
    discovered.found
      .find(_.info.id == plugin)
      .map(found => PluginSet.Entry(found.info, PluginSet.Status.Failed(NonEmptyVector.one(problem))))

  final private case class Added(
      vaults: Vector[Staged.Contribution[SecretVault]],
      fetchers: Vector[Staged.Contribution[SourceFetcher]],
      collections: Vector[Staged.Contribution[SourceCollection]],
      catalogues: Vector[Staged.Contribution[EventCatalogue]],
      gazetteers: Vector[Staged.Contribution[GazetteerSource]]
  )

  final private case class Progress(
      entries: Vector[PluginSet.Entry],
      vaults: Vector[Staged.Contribution[SecretVault]],
      fetchers: Vector[Staged.Contribution[SourceFetcher]],
      asked: Vector[(Plugin.Info.Id, Map[Credential.Setting, PluginSet.Reference])],
      credentials: Map[PluginSet.Held, Secret[SecretVault.Revealed]],
      notes: Vector[KernelProblem],
      keyrings: Vector[Keyring],
      collections: Vector[Staged.Contribution[SourceCollection]],
      catalogues: Vector[Staged.Contribution[EventCatalogue]],
      gazetteers: Vector[Staged.Contribution[GazetteerSource]]
  ):
    def entered(info: Plugin.Info, status: PluginSet.Status): Progress =
      Progress(
        entries :+ PluginSet.Entry(info, status),
        vaults,
        fetchers,
        asked,
        credentials,
        notes,
        keyrings,
        collections,
        catalogues,
        gazetteers
      )

    def added(
        info: Plugin.Info,
        contributed: Added,
        references: Map[Credential.Setting, PluginSet.Reference],
        keyring: Keyring
    ): Progress =
      Progress(
        entries :+ PluginSet.Entry(info, PluginSet.Status.Registered),
        vaults ++ contributed.vaults,
        fetchers ++ contributed.fetchers,
        asked :+ (info.id -> references),
        credentials,
        notes,
        keyrings :+ keyring,
        collections ++ contributed.collections,
        catalogues ++ contributed.catalogues,
        gazetteers ++ contributed.gazetteers
      )

    def carried(info: Plugin.Info, previous: PluginSet): Progress =
      Progress(
        entries :+ PluginSet.Entry(info, previous.status(info.id).getOrElse(PluginSet.Status.Disabled)),
        vaults ++ Progress.kept(info, previous = previous.vaults, current = vaults),
        fetchers ++ Progress.kept(info, previous = previous.fetchers, current = fetchers),
        asked,
        credentials ++ previous.credentials.filter((held, _) => held.plugin == info.id),
        notes,
        keyrings,
        collections ++ Progress.kept(info, previous = previous.collections, current = collections),
        catalogues ++ Progress.kept(info, previous = previous.catalogues, current = catalogues),
        gazetteers ++ Progress.kept(info, previous = previous.gazetteers, current = gazetteers)
      )

  private object Progress:
    def start: Progress =
      Progress(
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Map.empty,
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Vector.empty
      )

    def kept[A](
        info: Plugin.Info,
        previous: Vector[Staged.Contribution[A]],
        current: Vector[Staged.Contribution[A]]
    ): Vector[Staged.Contribution[A]] =
      val taken = current.map(_.id).toSet
      previous.filter(contribution => contribution.plugin == info.id && !taken.contains(contribution.id))
