package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import plugin.api.{AiCapabilities, AiCheck, AiFailure, AiHttp, AiProvider, AiRun, AiRuntime, Plugin, Registry}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.plugins.{Keyring, PluginSet, Staged}
import util.plugins.guard.{AiCall, GrantedAiHttp, GrantedAiRun, Guarded}
import util.process.Processes
import util.runtime.Live
import util.storage.{Files, Location, Root}

final class PluginModelClients(
    plugins: Live[PluginSet],
    guarded: Guarded,
    outbound: Http^,
    listening: PluginModelClients.Listening,
    runtimes: Option[PluginModelClients.Runtimes^]
) extends ModelClients,
      PluginPlanReader.Source:
  import PluginModelClients.*

  def reads(provider: ModelRef.Provider): Boolean =
    registered(plugins.current, ModelRef(provider, ModelRef.Model(""))).isRight && runtimes.isDefined

  def plan(ref: ModelRef, request: AiRuntime.Plan.Request): Either[Problems, AiRuntime.Plan] =
    runOf(ref)((call, run) => call.plan(request, run))

  def login(ref: ModelRef, request: AiRuntime.Login.Request): Either[Problems, AiRuntime.Login] =
    runOf(ref)((call, run) => call.login(request, run))

  private def runOf[A](ref: ModelRef)(
      use: (AiCall, AiRun^) => Either[Problems, Either[AiFailure, A]]
  ): Either[Problems, A] =
    val generation = plugins.current
    val admitted =
      for
        contribution <- registered(generation, ref)
        granted <- access(generation, contribution)
      yield (contribution, granted)
    val lent = admitted.flatMap((contribution, granted) =>
      runtimes match
        case None          => Left(NonEmptyVector.one(ModelClients.Problem.Failed(ref, PluginModelClients.unbounded)))
        case Some(bounded) =>
          Files.existing(Location.AgentHomes, bounded.trees) match
            case Right(trees) => ranOn(contribution, granted, bounded, trees)(use)
            case Left(_)      => ranOn(contribution, granted, bounded, Files.inMemory(Location.AgentHomes))(use)
    )
    lent.flatMap(_.left.map(failure => NonEmptyVector.one(PluginModelClients.problem(ref, failure))))

  private def ranOn[A](
      contribution: Staged.Contribution[AiProvider],
      granted: PluginSet.Access,
      bounded: PluginModelClients.Runtimes^,
      trees: Files^
  )(use: (AiCall, AiRun^) => Either[Problems, Either[AiFailure, A]]): Either[Problems, Either[AiFailure, A]] =
    GrantedAiRun
      .lent(
        granted.grants,
        granted.settings,
        bounded.launcher,
        trees,
        bounded.home,
        bounded.bounds,
        bounded.codex.held
      )(run => use(guarded.ai(contribution), run))
      .flatten

  def client(ref: ModelRef): Either[Problems, ModelClient] =
    val generation = plugins.current
    val admitted =
      for
        contribution <- registered(generation, ref)
        call = guarded.ai(contribution)
        described <- call.describe
        _ <- Either.cond(
          !(described.capabilities.has(AiCapabilities.Feature.PersonalPlan) && listening == Listening.Remote),
          (),
          NonEmptyVector.one(ModelClients.Problem.PlanOutsideLoopback(ref))
        )
        checked <- call.check(PluginModelClient.model(ref))
        _ <- checked.left.map(failure =>
          NonEmptyVector.one(failure match
            case AiFailure.Limited(_) | AiFailure.LimitedUntil(_) => PluginModelClients.problem(ref, failure)
            case AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) |
                AiFailure.Answered(_, _, _) | AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) |
                AiFailure.Ungranted(_) | AiFailure.UngrantedCommand(_) | AiFailure.Unlaunched(_, _) |
                AiFailure.Overran(_, _) | AiFailure.Charged(_, _) =>
              ModelClients.Problem.Unready(ref, PluginModelClients.failure(failure)))
        )
        granted <- access(generation, contribution)
        kind <- call.runtime
      yield (contribution, call, granted, PluginModelClient.features(described.capabilities), kind)
    admitted match
      case Left(problems)                                        => Left(problems)
      case Right((_, call, granted, _, AiCall.Kind.CommandLine)) =>
        runtimes match
          case Some(bounded) => Right(PluginStepClient(ref, call, granted, bounded))
          case None          => Left(NonEmptyVector.one(ModelClients.Problem.Failed(ref, PluginModelClients.unbounded)))
      case Right((contribution, call, granted, features, AiCall.Kind.Turns)) =>
        Right(PluginModelClient(ref, call, lent(generation, contribution, granted), features))

  def providers: Either[Problems, Vector[ModelClients.Provider]] =
    val generation = plugins.current
    val switchedOff = generation.plugins.collect {
      case PluginSet.Entry(info, PluginSet.Status.Disabled) if provided(info.id).isDefined =>
        ModelClients.Provider(
          name = provided(info.id).getOrElse(ModelRef.Provider("")),
          plugin = ModelClients.PluginName.lift.carried(info.id),
          title = ModelClients.Title.lift.carried(info.id),
          description = ModelClients.Title(""),
          features = Set.empty,
          state = ModelClients.State.SwitchedOff
        )
    }
    generation.ai
      .foldLeft[Either[Problems, Vector[ModelClients.Provider]]](Right(Vector.empty)) { (before, contribution) =>
        for
          found <- before
          described <- guarded.ai(contribution).describe
        yield found :+ ModelClients.Provider(
          name = ModelRef.Provider.lift.carried(contribution.id),
          plugin = ModelClients.PluginName.lift.carried(contribution.plugin),
          title = ModelClients.Title.lift.carried(described.title),
          description = ModelClients.Title.lift.carried(described.description),
          features = PluginModelClient.features(described.capabilities),
          state = ModelClients.State.Registered
        )
      }
      .map(_ ++ switchedOff)

  def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] =
    val generation = plugins.current
    val ref = ModelRef(provider, ModelRef.Model(""))
    val granted =
      for
        contribution <- registered(generation, ref)
        found <- access(generation, contribution)
      yield (contribution, found)
    granted match
      case Left(problems)               => Left(problems)
      case Right((contribution, found)) =>
        for
          listed <- guarded.ai(contribution).models(lent(generation, contribution, found))
          names <- listed.left.map(failure =>
            NonEmptyVector.one(ModelClients.Problem.Unlisted(provider, PluginModelClients.failure(failure)))
          )
        yield names.map(name => ModelRef(provider, ModelRef.Model.lift.carried(name)))

  def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
    val generation = plugins.current
    val refused = client(ref).left.toOption.fold(Vector.empty)(_.toVector)
    generation.ai.find(_.id == Registry.Id.lift.carried(ref.provider)) match
      case None               => Right(ModelClients.Doctor(ref, refused, Vector.empty))
      case Some(contribution) =>
        access(generation, contribution) match
          case Left(problems) => Left(problems)
          case Right(found)   =>
            guarded
              .ai(contribution)
              .doctor(PluginModelClients.reach(reach), lent(generation, contribution, found))
              .map(checks => ModelClients.Doctor(ref, refused, checks.map(PluginModelClients.check)))

  private def access(
      generation: PluginSet,
      contribution: Staged.Contribution[AiProvider]
  ): Either[Problems, PluginSet.Access] =
    generation.access
      .get(contribution.plugin)
      .toRight(NonEmptyVector.one(PluginSet.Problem.NotInstalled(contribution.plugin)))

  private def lent(
      generation: PluginSet,
      contribution: Staged.Contribution[AiProvider],
      found: PluginSet.Access
  ): GrantedAiHttp^ =
    val keyring = Keyring(contribution.plugin)
    keyring.settle(generation)
    GrantedAiHttp(found.grants, found.settings, keyring, outbound)

object PluginModelClients:
  enum Listening derives CanEqual:
    case Loopback, Remote

  final case class Runtimes(
      launcher: Processes,
      trees: Root,
      home: Root,
      bounds: GrantedAiRun.Bounds,
      codex: CodexHome
  )

  private[models] def unbounded: ModelClients.Failure =
    ModelClients.Failure.Unset(ModelClients.Setting("plugin-host.runtimes"))

  private def provided(plugin: Plugin.Info.Id): Option[ModelRef.Provider] =
    Option.when(plugin.plain.startsWith("ai-"))(ModelRef.Provider.lift.carried(Plugin.Info.Id.of(plugin.plain.drop(3))))

  private def registered(
      generation: PluginSet,
      ref: ModelRef
  ): Either[Problems, Staged.Contribution[AiProvider]] =
    val id = Registry.Id.lift.carried(ref.provider)
    generation.ai.find(_.id == id).toRight {
      val switchedOff = generation.plugins.collectFirst {
        case PluginSet.Entry(info, PluginSet.Status.Disabled)
            if provided(info.id).contains(ref.provider) || info.id.plain == id.plain =>
          ModelClients.Problem.SwitchedOff(ref, ModelClients.PluginName.lift.carried(info.id))
      }
      NonEmptyVector.one(
        switchedOff.getOrElse(
          ModelClients.Problem.Unknown(ref, generation.ai.map(entry => ModelRef.Provider.lift.carried(entry.id)))
        )
      )
    }

  private[models] def failure(failure: AiFailure): ModelClients.Failure = failure match
    case AiFailure.Unset(setting)            => ModelClients.Failure.Unset(ModelClients.Setting.lift.carried(setting))
    case AiFailure.Unusable(setting, reason) =>
      ModelClients.Failure.Unusable(
        ModelClients.Setting.lift.carried(setting),
        ModelClients.Reason.lift.carried(reason)
      )
    case AiFailure.Unsupported(reason) => ModelClients.Failure.Unsupported(ModelClients.Reason.lift.carried(reason))
    case AiFailure.Answered(url, status, said) =>
      ModelClients.Failure.Answered(
        ModelClients.Url.lift.carried(url),
        ModelClients.Status.lift.carried(status),
        ModelClients.Reason.lift.carried(said)
      )
    case AiFailure.Unreadable(url, reason) =>
      ModelClients.Failure.Unreadable(ModelClients.Url.lift.carried(url), ModelClients.Reason.lift.carried(reason))
    case AiFailure.Unreachable(url, reason) =>
      ModelClients.Failure.Unreachable(ModelClients.Url.lift.carried(url), ModelClients.Reason.lift.carried(reason))
    case AiFailure.Ungranted(url)            => ModelClients.Failure.Ungranted(ModelClients.Url.lift.carried(url))
    case AiFailure.UngrantedCommand(setting) =>
      ModelClients.Failure.UngrantedCommand(ModelClients.Setting.lift.carried(setting))
    case AiFailure.Unlaunched(setting, reason) =>
      ModelClients.Failure.Unlaunched(
        ModelClients.Setting.lift.carried(setting),
        ModelClients.Reason.lift.carried(reason)
      )
    case AiFailure.Overran(setting, seconds) =>
      ModelClients.Failure.Overran(
        ModelClients.Setting.lift.carried(setting),
        ModelClients.Seconds.lift.carried(seconds)
      )
    case AiFailure.Limited(_) | AiFailure.LimitedUntil(_) =>
      ModelClients.Failure.Unsupported(ModelClients.Reason("a plan limit"))
    case AiFailure.Charged(failed, _) => PluginModelClients.failure(failed)

  private[models] def problems(ref: ModelRef, failure: AiFailure): Problems = failure match
    case AiFailure.Charged(failed, spent) =>
      problems(ref, failed).appended(ModelClient.Charged(PluginModelClient.usage(spent)))
    case other @ (AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) |
        AiFailure.Answered(_, _, _) | AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) |
        AiFailure.Ungranted(_) | AiFailure.Limited(_) | AiFailure.LimitedUntil(_) | AiFailure.UngrantedCommand(_) |
        AiFailure.Unlaunched(_, _) | AiFailure.Overran(_, _)) =>
      NonEmptyVector.one(problem(ref, other))

  private[models] def problem(ref: ModelRef, failure: AiFailure): ModelClients.Problem = failure match
    case AiFailure.Charged(failed, _)  => problem(ref, failed)
    case AiFailure.Limited(retryAfter) =>
      ModelClients.Problem.Limited(ref, retryAfter.map(ModelClients.Seconds.lift.carried(_)))
    case AiFailure.LimitedUntil(resetsAt) =>
      ModelClients.Problem.LimitedUntil(ref, ModelClients.Seconds.lift.carried(resetsAt))
    case other @ (AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) |
        AiFailure.Answered(_, _, _) | AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) |
        AiFailure.Ungranted(_) | AiFailure.UngrantedCommand(_) | AiFailure.Unlaunched(_, _) |
        AiFailure.Overran(_, _)) =>
      ModelClients.Problem.Failed(ref, PluginModelClients.failure(other))

  private def reach(reach: ModelClients.Reach): AiCheck.Reach = reach match
    case ModelClients.Reach.Offline => AiCheck.Reach.Offline
    case ModelClients.Reach.Online  => AiCheck.Reach.Online

  private def check(found: AiCheck): ModelClients.Check =
    ModelClients.Check(
      ModelClients.Title.lift.carried(found.name),
      found.level match
        case AiCheck.Level.Ok   => ModelClients.Check.Level.Ok
        case AiCheck.Level.Warn => ModelClients.Check.Level.Warn
        case AiCheck.Level.Fail => ModelClients.Check.Level.Fail
      ,
      ModelClients.Title.lift.carried(found.detail)
    )
