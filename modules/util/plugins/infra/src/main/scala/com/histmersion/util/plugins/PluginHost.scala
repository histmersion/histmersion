package com.histmersion
package util.plugins

import domain.kernel.entity.IdSource
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import kernel.Secret
import plugin.api.{
  AiProvider,
  Credential,
  EventCatalogue,
  GazetteerSource,
  Log,
  MediaCollection,
  Plugin,
  Registry,
  SecretVault,
  Settings,
  SiteTypeRefiner,
  SourceCollection,
  SourceFetcher
}
import util.http.Http as Outbound
import util.nonempty.NonEmptyVector
import util.plugins.guard.{GrantedFiles, GrantedHttp, GrantedProcesses, Guarded, HostPacing, PluginCall}
import util.process.Processes as Launcher

import scala.annotation.tailrec

final class PluginHost(
    guarded: Guarded,
    logs: Plugin.Info.Id => Log,
    outbound: Outbound,
    launcher: Launcher,
    names: IdSource,
    paces: Option[HostPacing.Clock] = None,
    launches: Option[GrantedProcesses.Bounds] = None
):
  private val pacingClock: HostPacing.Clock = paces.getOrElse(HostPacing.Clock.live(guarded.clock))

  def generation(
      discovered: Guarded.Discovered,
      configuration: PluginSet.Configuration,
      previous: PluginSet,
      rebuild: PluginSet.Rebuild
  ): PluginSet =
    val ordered = configuration.order
    val lineup = Lineup.of(discovered.found.map(_.info), ordered.getOrElse(Vector.empty), Plugin.Spi.current)
    val admitted = lineup.admitted.flatMap(info => discovered.found.find(_.info == info))
    val unclaimed = configuration.configured
      .filterNot(id => discovered.found.exists(_.info.id == id))
      .map(PluginSet.Problem.UnclaimedSettings(_))
    val notes =
      discovered.problems ++ ordered.left.toOption.toVector.flatMap(_.toVector) ++ lineup.problems ++ unclaimed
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
                  case Right(true)                                           =>
                    registered(found, block, PluginHost.approved(found, configuration, loader), progress)
        admit(later, loader, configuration, previous, rebuild, ready(advanced))

  @tailrec private def ready(progress: PluginHost.Progress): PluginHost.Progress =
    val (resolved, deferred) =
      pass(
        waiting = progress.waiting,
        progress.resolution,
        deferred = List.empty,
        progress.keyrings,
        PluginHost.Asking.Registering
      )
    val next = progress.settled(resolved, deferred)
    if resolved.accepted.size > progress.resolution.accepted.size && deferred.nonEmpty then ready(next)
    else next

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
          GrantedHttp(granted, keyring, outbound, settings = Some(block.settings)),
          GrantedFiles(granted, block.settings, names),
          GrantedProcesses(granted, launcher, block.settings, keyring, launches),
          HostPacing(pacingClock),
          found.info.id,
          granted,
          vaultIds = progress.resolution.accepted.flatMap(_.added.vaults.map(_.id)).toSet,
          fetcherIds = progress.resolution.accepted.flatMap(_.added.fetchers.map(_.id)).toSet,
          collectionIds = progress.resolution.accepted.flatMap(_.added.collections.map(_.id)).toSet,
          catalogueIds = progress.resolution.accepted.flatMap(_.added.catalogues.map(_.id)).toSet,
          gazetteerIds = progress.resolution.accepted.flatMap(_.added.gazetteers.map(_.id)).toSet,
          refinerIds = progress.resolution.accepted.flatMap(_.added.refiners.map(_.id)).toSet,
          mediaIds = progress.resolution.accepted.flatMap(_.added.media.map(_.id)).toSet,
          aiIds = progress.resolution.accepted.flatMap(_.added.ai.map(_.id)).toSet,
          ownership = found.ownership
        )
        registered = context.lend(lent => guarded.register(found, block.settings, lent))
        added = PluginHost.Added(
          context.secretVaults.staged,
          context.sourceFetchers.staged,
          context.sourceCollections.staged,
          context.eventCatalogues.staged,
          context.gazetteerSources.staged,
          context.siteTypeRefiners.staged,
          context.mediaCollections.staged,
          context.aiProviders.staged,
          Some(PluginSet.Access(granted, block.settings))
        )
        _ <- registered
        asked <- block.asked
      yield (asked, added)
    outcome match
      case Left(problems)        => progress.entered(found.info, PluginSet.Status.Failed(problems))
      case Right((asked, added)) =>
        progress.added(found.info, added, asked, keyring)

  private def resolved(
      progress: PluginHost.Progress,
      refused: Vector[PluginSet.Entry],
      notes: Vector[KernelProblem]
  ): PluginSet =
    val admitted = settle(progress.waiting, progress.resolution, progress.keyrings)
    val failed = admitted.failed
    val kept = progress.pending.filter(candidate => admitted.accepted.exists(_.info.id == candidate.info.id))
    PluginSet(
      plugins = (progress.entries ++ refused).map(entry =>
        failed
          .get(entry.info.id)
          .fold(entry)(problems => PluginSet.Entry(entry.info, PluginSet.Status.Failed(problems)))
      ),
      vaults = kept.flatMap(_.added.vaults),
      fetchers = kept.flatMap(_.added.fetchers),
      credentials = admitted.held,
      collections = kept.flatMap(_.added.collections),
      catalogues = kept.flatMap(_.added.catalogues),
      gazetteers = kept.flatMap(_.added.gazetteers),
      refiners = kept.flatMap(_.added.refiners),
      media = kept.flatMap(_.added.media),
      ai = kept.flatMap(_.added.ai),
      access = kept.flatMap(candidate => candidate.added.access.map(candidate.info.id -> _)).toMap,
      notes = notes ++ progress.notes
    )

  @tailrec private def settle(
      waiting: List[PluginHost.Candidate],
      resolution: PluginHost.Resolution,
      keyrings: Vector[Keyring]
  ): PluginHost.Resolution =
    val asked = batched(waiting, resolution)
    val (advanced, deferred) =
      pass(waiting = waiting, asked, deferred = List.empty, keyrings, PluginHost.Asking.Settling)
    if deferred.isEmpty then advanced
    else if advanced.accepted.size == asked.accepted.size then stuck(deferred, advanced)
    else settle(deferred, advanced, keyrings)

  private def batched(waiting: List[PluginHost.Candidate], resolution: PluginHost.Resolution): PluginHost.Resolution =
    resolution.answered(resolution.vaults.map { vault =>
      val references = waiting
        .flatMap(_.asked.values.collect {
          case PluginSet.Reference.Vault(name, inVault) if name == vault.id && !resolution.asked(name, inVault) =>
            inVault
        })
        .distinct
        .toVector
      if references.isEmpty then Map.empty
      else
        guarded
          .resolveAll(vault, references)
          .map((reference, answer) => (vault.id -> reference) -> answer.map(Secret(_)))
          .toMap
    })

  @tailrec private def stuck(
      waiting: List[PluginHost.Candidate],
      resolution: PluginHost.Resolution
  ): PluginHost.Resolution = waiting match
    case Nil                => resolution
    case candidate :: later =>
      val problems = credentials(candidate.info.id, candidate.asked, resolution).left.toOption
      stuck(later, problems.fold(resolution)(resolution.refused(candidate.info.id, _)))

  @tailrec private def pass(
      waiting: List[PluginHost.Candidate],
      resolution: PluginHost.Resolution,
      deferred: List[PluginHost.Candidate],
      keyrings: Vector[Keyring],
      asking: PluginHost.Asking
  ): (PluginHost.Resolution, List[PluginHost.Candidate]) = waiting match
    case Nil                => (resolution, deferred.reverse)
    case candidate :: later =>
      val missing = candidate.asked.values.exists {
        case PluginSet.Reference.Vault(id, _) =>
          asking == PluginHost.Asking.Registering || !resolution.vaults.exists(_.id == id)
        case PluginSet.Reference.Revealed(_) => false
      }
      if missing then pass(waiting = later, resolution, deferred = candidate :: deferred, keyrings, asking)
      else
        val outcome = for
          held <- credentials(candidate.info.id, candidate.asked, resolution)
          _ <- candidate.added.admissible(candidate.info.id, resolution.accepted.map(_.added))
        yield held
        val advanced = outcome match
          case Left(problems) => resolution.refused(candidate.info.id, problems)
          case Right(held)    =>
            keyrings.foreach(keyring => if keyring.plugin == candidate.info.id then keyring.admitted(held))
            resolution.admitted(candidate, held)
        pass(waiting = later, advanced, deferred = deferred, keyrings, asking)

  private def credentials(
      plugin: Plugin.Info.Id,
      asked: Map[Credential.Setting, PluginSet.Reference],
      resolution: PluginHost.Resolution
  ): Either[Problems, Map[PluginSet.Held, Secret[SecretVault.Revealed]]] =
    val answers = asked.toVector.map((setting, reference) =>
      PluginSet.Held(plugin, setting) -> revealed(plugin, setting, reference, resolution)
    )
    NonEmptyVector.from(answers.flatMap(_._2.left.toOption.toVector.flatMap(_.toVector))) match
      case Some(problems) => Left(problems)
      case None           => Right(answers.collect { case (held, Right(secret)) => held -> secret }.toMap)

  private def revealed(
      plugin: Plugin.Info.Id,
      setting: Credential.Setting,
      reference: PluginSet.Reference,
      resolution: PluginHost.Resolution
  ): Either[Problems, Secret[SecretVault.Revealed]] =
    reference match
      case PluginSet.Reference.Revealed(secret)     => Right(secret)
      case PluginSet.Reference.Vault(name, inVault) =>
        resolution.answer(name, inVault) match
          case Some(answer) => answer
          case None         =>
            resolution.vaults.find(_.id == name) match
              case Some(vault) => guarded.resolve(vault, inVault).map(Secret(_))
              case None        =>
                Left(NonEmptyVector.one(PluginSet.Problem.NoVault(plugin, Settings.Key.lift.rewrapped(setting), name)))

object PluginHost:
  private[plugins] def approved(
      found: Guarded.Found,
      configuration: PluginSet.Configuration,
      loader: ClassLoader
  ): Either[Problems, Grants] =
    configuration.grants(found.info, loader).flatMap { grants =>
      if Guarded.firstParty(found) == Guarded.Party.First then Right(grants)
      else
        configuration.approval(found.info, loader).flatMap {
          case Grants.Approval.Approved         => Right(grants)
          case Grants.Approval.Awaiting(digest) =>
            Left(NonEmptyVector.one(PluginSet.Problem.Unapproved(found.info.id, digest)))
        }
    }

  private def refusedEntry(discovered: Guarded.Discovered): PartialFunction[PluginSet.Problem, PluginSet.Entry] =
    Function.unlift(problem => refusal(problem).flatMap(plugin => entry(discovered, plugin, problem)))

  private def refusal(problem: PluginSet.Problem): Option[Plugin.Info.Id] = problem match
    case PluginSet.Problem.Duplicate(plugin)      => Some(plugin)
    case PluginSet.Problem.OtherSpi(plugin, _, _) => Some(plugin)
    case PluginSet.Problem.Misnamed(plugin)       => Some(plugin)
    case PluginSet.Problem.Reserved(plugin)       => Some(plugin)
    case PluginSet.Problem.Unloadable(_) | PluginSet.Problem.NotInstalled(_) | PluginSet.Problem.UnclaimedSettings(_) |
        PluginSet.Problem.UnknownSetting(_, _) | PluginSet.Problem.Unreadable(_, _) |
        PluginSet.Problem.NoReference(_, _) | PluginSet.Problem.Unset(_, _, _) | PluginSet.Problem.Unpassable(_, _, _) |
        PluginSet.Problem.Unapproved(_, _) | PluginSet.Problem.NoVault(_, _, _) | PluginSet.Problem.UnreadableOrder |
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
      gazetteers: Vector[Staged.Contribution[GazetteerSource]],
      refiners: Vector[Staged.Contribution[SiteTypeRefiner]],
      media: Vector[Staged.Contribution[MediaCollection]],
      ai: Vector[Staged.Contribution[AiProvider]],
      access: Option[PluginSet.Access]
  ):
    def admissible(plugin: Plugin.Info.Id, earlier: Vector[Added]): Either[Problems, Unit] =
      val occupied = conflicts(added = vaults, earlier = earlier.flatMap(_.vaults)) ||
        conflicts(added = fetchers, earlier = earlier.flatMap(_.fetchers)) ||
        conflicts(added = collections, earlier = earlier.flatMap(_.collections)) ||
        conflicts(added = catalogues, earlier = earlier.flatMap(_.catalogues)) ||
        conflicts(added = gazetteers, earlier = earlier.flatMap(_.gazetteers)) ||
        conflicts(added = refiners, earlier = earlier.flatMap(_.refiners)) ||
        conflicts(added = media, earlier = earlier.flatMap(_.media)) ||
        conflicts(added = ai, earlier = earlier.flatMap(_.ai))
      Either.cond(
        !occupied,
        (),
        NonEmptyVector.one(PluginCall.Problem.Failed(plugin, Plugin.Failure.Invalid(Plugin.Failure.Field("id"))))
      )

    private def conflicts[A](added: Vector[Staged.Contribution[A]], earlier: Vector[Staged.Contribution[A]]): Boolean =
      added.exists(contribution => earlier.exists(_.id == contribution.id))

  final private case class Candidate(
      info: Plugin.Info,
      added: Added,
      asked: Map[Credential.Setting, PluginSet.Reference],
      held: Map[PluginSet.Held, Secret[SecretVault.Revealed]]
  )

  final private case class Resolution(
      accepted: Vector[Candidate],
      held: Map[PluginSet.Held, Secret[SecretVault.Revealed]],
      failed: Map[Plugin.Info.Id, Problems],
      answers: Map[(Registry.Id, SecretVault.Reference), Either[Problems, Secret[SecretVault.Revealed]]]
  ):
    def vaults: Vector[Staged.Contribution[SecretVault]] = accepted.flatMap(_.added.vaults)
    def refused(plugin: Plugin.Info.Id, problems: Problems): Resolution =
      Resolution(accepted, held, failed.updated(plugin, problems), answers)
    def admitted(candidate: Candidate, credentials: Map[PluginSet.Held, Secret[SecretVault.Revealed]]): Resolution =
      Resolution(accepted :+ candidate, held ++ candidate.held ++ credentials, failed, answers)
    def asked(vault: Registry.Id, reference: SecretVault.Reference): Boolean = answers.contains(vault -> reference)
    def answer(
        vault: Registry.Id,
        reference: SecretVault.Reference
    ): Option[Either[Problems, Secret[SecretVault.Revealed]]] = answers.get(vault -> reference)
    def answered(
        resolved: Vector[Map[(Registry.Id, SecretVault.Reference), Either[Problems, Secret[SecretVault.Revealed]]]]
    ): Resolution =
      Resolution(accepted, held, failed, answers ++ resolved.flatten)

  private object Resolution:
    def empty: Resolution = Resolution(Vector.empty, Map.empty, Map.empty, Map.empty)

  private enum Asking derives CanEqual:
    case Registering, Settling

  final private case class Progress(
      entries: Vector[PluginSet.Entry],
      notes: Vector[KernelProblem],
      keyrings: Vector[Keyring],
      pending: Vector[Candidate],
      resolution: Resolution,
      waiting: List[Candidate]
  ):
    def settled(resolved: Resolution, deferred: List[Candidate]): Progress =
      Progress(entries, notes, keyrings, pending, resolved, deferred)

    def entered(info: Plugin.Info, status: PluginSet.Status): Progress =
      Progress(
        entries :+ PluginSet.Entry(info, status),
        notes,
        keyrings,
        pending,
        resolution,
        waiting
      )

    def added(
        info: Plugin.Info,
        contributed: Added,
        references: Map[Credential.Setting, PluginSet.Reference],
        keyring: Keyring
    ): Progress =
      Progress(
        entries :+ PluginSet.Entry(info, PluginSet.Status.Registered),
        notes,
        keyrings :+ keyring,
        pending :+ Candidate(info, contributed, references, Map.empty),
        resolution,
        waiting :+ Candidate(info, contributed, references, Map.empty)
      )

    def carried(info: Plugin.Info, previous: PluginSet): Progress =
      val candidate = Option.when(previous.status(info.id).contains(PluginSet.Status.Registered))(
        Candidate(
          info,
          Added(
            previous.vaults.filter(_.plugin == info.id),
            previous.fetchers.filter(_.plugin == info.id),
            previous.collections.filter(_.plugin == info.id),
            previous.catalogues.filter(_.plugin == info.id),
            previous.gazetteers.filter(_.plugin == info.id),
            previous.refiners.filter(_.plugin == info.id),
            previous.media.filter(_.plugin == info.id),
            previous.ai.filter(_.plugin == info.id),
            previous.access.get(info.id)
          ),
          Map.empty,
          previous.credentials.filter((held, _) => held.plugin == info.id)
        )
      )
      Progress(
        entries :+ PluginSet.Entry(info, previous.status(info.id).getOrElse(PluginSet.Status.Disabled)),
        notes,
        keyrings,
        pending ++ candidate,
        resolution,
        waiting ++ candidate
      )

  private object Progress:
    def start: Progress =
      Progress(Vector.empty, Vector.empty, Vector.empty, Vector.empty, Resolution.empty, List.empty)
