package com.histmersion
package api.automation.models

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query}

sealed trait ModelOperations[I, O]

object ModelOperations extends Catalogue[ModelOperations], Rendered[ModelOperations]:
  case object Models extends ModelOperations[Unit, ModelsInfo] with Requires[Permission.SettingsRead]
  case object SetChain
      extends ModelOperations[(ModelsInfo.Role, ModelsInfo.ChainSet), ModelsInfo.RoleChain]
      with Requires[Permission.SettingsWrite]
  case object ResetChain
      extends ModelOperations[ModelsInfo.Role, ModelsInfo.RoleChain]
      with Requires[Permission.SettingsWrite]
  case object SetAllowance
      extends ModelOperations[ModelsInfo.AllowanceSet, ModelsInfo.AllowanceStatus]
      with Requires[Permission.SettingsWrite]
  case object RemoveAllowance
      extends ModelOperations[ModelsInfo.Target, ModelsInfo.Removed]
      with Requires[Permission.SettingsWrite]
  case object Quota extends ModelOperations[Unit, QuotaInfo] with Requires[Permission.SettingsRead]
  case object SetPool
      extends ModelOperations[(QuotaInfo.Pool, QuotaInfo.PoolSet), QuotaInfo.PoolStatus]
      with Requires[Permission.SettingsWrite]
  case object SetFallthrough
      extends ModelOperations[(ModelsInfo.Role, QuotaInfo.FallthroughSet), QuotaInfo]
      with Requires[Permission.SettingsWrite]
  case object Refresh
      extends ModelOperations[QuotaInfo.Refresh, Vector[QuotaInfo.Refreshed]]
      with Requires[Permission.SettingsWrite]
  case object Doctor
      extends ModelOperations[Option[DoctorInfo.Offline], DoctorInfo]
      with Requires[Permission.SettingsRead]
  case object Probe extends ModelOperations[ProbeInfo.Probe, ProbeInfo] with Requires[Permission.SettingsWrite]
  case object Providers extends ModelOperations[Unit, ProvidersInfo] with Requires[Permission.SettingsRead]
  case object SwitchProvider
      extends ModelOperations[(ProvidersInfo.Name, ProvidersInfo.Switch), ProvidersInfo]
      with Requires[Permission.SettingsAdmin]

  def operations: Vector[Catalogue.Declared[ModelOperations, ?, ?]] =
    val models: Catalogue.Declared[ModelOperations, ?, ?] = declare(Models)
    val setChain: Catalogue.Declared[ModelOperations, ?, ?] = declare(SetChain)
    val resetChain: Catalogue.Declared[ModelOperations, ?, ?] = declare(ResetChain)
    val setAllowance: Catalogue.Declared[ModelOperations, ?, ?] = declare(SetAllowance)
    val removeAllowance: Catalogue.Declared[ModelOperations, ?, ?] = declare(RemoveAllowance)
    val quota: Catalogue.Declared[ModelOperations, ?, ?] = declare(Quota)
    val setPool: Catalogue.Declared[ModelOperations, ?, ?] = declare(SetPool)
    val setFallthrough: Catalogue.Declared[ModelOperations, ?, ?] = declare(SetFallthrough)
    val refresh: Catalogue.Declared[ModelOperations, ?, ?] = declare(Refresh)
    val doctor: Catalogue.Declared[ModelOperations, ?, ?] = declare(Doctor)
    val probe: Catalogue.Declared[ModelOperations, ?, ?] = declare(Probe)
    val providers: Catalogue.Declared[ModelOperations, ?, ?] = declare(Providers)
    val switchProvider: Catalogue.Declared[ModelOperations, ?, ?] = declare(SwitchProvider)
    Vector(
      models,
      setChain,
      resetChain,
      setAllowance,
      removeAllowance,
      quota,
      setPool,
      setFallthrough,
      refresh,
      doctor,
      probe,
      providers,
      switchProvider
    )

  override def words[I, O](declared: ModelOperations[I, O]): Vector[Command.Word] = declared match
    case Models          => Vector(Command.Word("agent"), Command.Word("models"))
    case SetChain        => Vector(Command.Word("agent"), Command.Word("models"), Command.Word("set"))
    case ResetChain      => Vector(Command.Word("agent"), Command.Word("models"), Command.Word("reset"))
    case SetAllowance    => Vector(Command.Word("agent"), Command.Word("allowance"))
    case RemoveAllowance => Vector(Command.Word("agent"), Command.Word("allowance"), Command.Word("reset"))
    case Quota           => Vector(Command.Word("agent"), Command.Word("quota"))
    case SetPool         => Vector(Command.Word("agent"), Command.Word("quota"), Command.Word("set"))
    case SetFallthrough  => Vector(Command.Word("agent"), Command.Word("quota"), Command.Word("fallthrough"))
    case Refresh         => Vector(Command.Word("agent"), Command.Word("quota"), Command.Word("refresh"))
    case Doctor          => Vector(Command.Word("agent"), Command.Word("doctor"))
    case Probe           => Vector(Command.Word("agent"), Command.Word("probe"))
    case Providers       => Vector(Command.Word("agent"), Command.Word("providers"))
    case SwitchProvider  => Vector(Command.Word("agent"), Command.Word("providers"), Command.Word("switch"))

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[ModelOperations] def of(text: String): ProjectionText = carry(text)

  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  override def projection[I, O](declared: ModelOperations[I, O]): Option[Projection] = declared match
    case SetChain =>
      Some(
        Projection(
          fields = Vector(Projection.Field(name("model"), Vector(name("models")), Projection.Encoding.Repeated)),
          confirmation = None,
          job = None
        )
      )
    case SetAllowance =>
      Some(
        Projection(
          fields = Vector(
            Projection.Field(name("target"), Vector(name("target")), Projection.Encoding.Text),
            Projection.Field(name("limit"), Vector(name("limits")), Projection.Encoding.Repeated),
            Projection.Field(name("reserve"), Vector(name("reservePct")), Projection.Encoding.Text)
          ),
          confirmation = None,
          job = None
        )
      )
    case Probe =>
      Some(
        Projection(
          fields = Vector(
            Projection.Field(name("citekey"), Vector(name("citekey")), Projection.Encoding.Text),
            Projection.Field(name("model"), Vector(name("model")), Projection.Encoding.Text)
          ),
          confirmation = None,
          job = None
        )
      )
    case SwitchProvider =>
      Some(
        Projection(
          fields = Vector(Projection.Field(name("on"), Vector(name("on")), Projection.Encoding.Json)),
          confirmation = None,
          job = None
        )
      )
    case Models | ResetChain | RemoveAllowance | Quota | SetPool | SetFallthrough | Refresh | Doctor | Providers =>
      None

  def markdown[I, O](declared: ModelOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Models          => ModelsInfo.markdown(answer)
    case SetChain        => ModelsInfo.RoleChain.markdown(answer)
    case ResetChain      => ModelsInfo.RoleChain.markdown(answer)
    case SetAllowance    => ModelsInfo.AllowanceStatus.markdown(answer)
    case RemoveAllowance => ModelsInfo.Removed.markdown(answer)
    case Quota           => QuotaInfo.markdown(answer)
    case SetPool         => QuotaInfo.PoolStatus.markdown(answer)
    case SetFallthrough  => QuotaInfo.markdown(answer)
    case Refresh         => QuotaInfo.Refreshed.markdown(answer)
    case Doctor          => DoctorInfo.markdown(answer)
    case Probe           => ProbeInfo.markdown(answer)
    case Providers       => ProvidersInfo.markdown(answer)
    case SwitchProvider  => ProvidersInfo.markdown(answer)

  private def refreshed: KindlingsJsonValueCodec[Vector[QuotaInfo.Refreshed]] =
    summon[KindlingsJsonValueCodec[Vector[QuotaInfo.Refreshed]]]
  private def refreshedShape: KindlingsSchema[Vector[QuotaInfo.Refreshed]] =
    summon[KindlingsSchema[Vector[QuotaInfo.Refreshed]]]

  private def role: Input[ModelsInfo.Role] =
    Input.capture(path[ModelsInfo.Role]("role").description("a step role: probe, extractor, reviewer, …"))

  private def pool: Input[QuotaInfo.Pool] =
    Input.capture(path[QuotaInfo.Pool]("pool").description("claude-plan or chatgpt-plan"))

  private def noMcp: Surfaces =
    Surfaces.Only(NonEmptyVector.of(Surface.Rest, Surface.Cli), Rationale("master exposes no MCP tool for it"))

  def operation[I, O](declared: ModelOperations[I, O]): Operation[I, O] = declared match
    case Models =>
      Operation(
        id = Operation.Id("agent_models"),
        summary = Operation.Summary(
          "each step role's model chain in effect (saved over config) with every model's standing, the model a " +
            "run would use now, its paid fallthrough, and the allowances"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "agents", "models"), Output.body(Operation.json[ModelsInfo]))
      )
    case SetChain =>
      Operation(
        id = Operation.Id("set_agent_models"),
        summary = Operation.Summary(
          "save a step role's model chain over config: models in order, each provider:model; the first usable " +
            "one is used"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.pair(role.at("api", "agents", "models"), Input.body(Operation.json[ModelsInfo.ChainSet])),
          Output.body(Operation.json[ModelsInfo.RoleChain])
        )
      )
    case ResetChain =>
      Operation(
        id = Operation.Id("reset_agent_models"),
        summary = Operation.Summary("drop a step role's saved model chain, so config's applies again"),
        surfaces = noMcp,
        exchange =
          Exchange.delete(role.at("api", "agents", "models"), Output.body(Operation.json[ModelsInfo.RoleChain]))
      )
    case SetAllowance =>
      Operation(
        id = Operation.Id("set_agent_allowance"),
        summary = Operation.Summary(
          "save a model's or a provider's (provider:*) allowance over config: limits like 500k tokens/5h or " +
            "5 usd/day, and a reserve percent kept back"
        ),
        surfaces = noMcp,
        exchange = Exchange.put(
          Input.body(Operation.json[ModelsInfo.AllowanceSet]).at("api", "agents", "allowances"),
          Output.body(Operation.json[ModelsInfo.AllowanceStatus])
        )
      )
    case RemoveAllowance =>
      Operation(
        id = Operation.Id("reset_agent_allowance"),
        summary = Operation.Summary("drop a target's saved allowance, so config's applies again"),
        surfaces = noMcp,
        exchange = Exchange.delete(
          Input
            .query(query[ModelsInfo.Target]("target").description("provider:model or provider:*"))
            .at("api", "agents", "allowances"),
          Output.body(Operation.json[ModelsInfo.Removed])
        )
      )
    case Quota =>
      Operation(
        id = Operation.Id("agent_quota"),
        summary = Operation.Summary(
          "the plan pools (claude-plan, chatgpt-plan): each window's last reading against its floor, the hold, " +
            "the provider's refusal, today's refreshes, and which roles may fall through to a paid key"
        ),
        surfaces = noMcp,
        exchange = Exchange.get(Input.empty.at("api", "agents", "quota"), Output.body(Operation.json[QuotaInfo]))
      )
    case SetPool =>
      Operation(
        id = Operation.Id("set_agent_quota"),
        summary = Operation.Summary(
          "hold or release a plan pool (a held pool is used by no run), and save its floors over config " +
            "(window=percent, …; empty drops the saved floors)"
        ),
        surfaces = noMcp,
        exchange = Exchange.put(
          Input.pair(pool.at("api", "agents", "quota"), Input.body(Operation.json[QuotaInfo.PoolSet])),
          Output.body(Operation.json[QuotaInfo.PoolStatus])
        )
      )
    case SetFallthrough =>
      Operation(
        id = Operation.Id("set_agent_fallthrough"),
        summary = Operation.Summary(
          "let a role's chain fall from a plan below its floor to a paid key, or stop it there; saved over config"
        ),
        surfaces = noMcp,
        exchange = Exchange.put(
          Input.pair(
            role.at("api", "agents", "quota", "fallthrough"),
            Input.body(Operation.json[QuotaInfo.FallthroughSet])
          ),
          Output.body(Operation.json[QuotaInfo])
        )
      )
    case Refresh =>
      Operation(
        id = Operation.Id("refresh_agent_quota"),
        summary = Operation.Summary("take a fresh reading of one plan pool, or of both"),
        surfaces = noMcp,
        exchange = Exchange.post(
          Input.body(Operation.json[QuotaInfo.Refresh]).at("api", "agents", "quota", "refresh"),
          Output.body(Operation.json[Vector[QuotaInfo.Refreshed]](using refreshed, refreshedShape))
        )
      )
    case Doctor =>
      Operation(
        id = Operation.Id("agent_doctor"),
        summary = Operation.Summary(
          "check every AI provider without spending anything: its own checks, each chained model's client, and " +
            "(unless offline) its free model listing; then every role's chain and the allowances"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .query(query[Option[DoctorInfo.Offline]]("offline").description("skip the providers' model listings"))
            .at("api", "agents", "doctor"),
          Output.body(Operation.json[DoctorInfo])
        )
      )
    case Probe =>
      Operation(
        id = Operation.Id("agent_probe"),
        summary = Operation.Summary(
          "one model call offered only get_source and asked for a source's citekey, exact title and year: proves " +
            "the model is reachable, calls tools and answers in the schema, and checks the answer against the record"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[ProbeInfo.Probe]).at("api", "agents", "probe"),
          Output.body(Operation.json[ProbeInfo])
        )
      )
    case Providers =>
      Operation(
        id = Operation.Id("agent_providers"),
        summary = Operation.Summary(
          "the AI providers switched on and off, and per agent role the model that would run now or why none " +
            "can (switched off, not signed in, not ready, allowance spent); says plainly when no role can run"
        ),
        surfaces = Surfaces.All,
        exchange =
          Exchange.get(Input.empty.at("api", "agents", "providers"), Output.body(Operation.json[ProvidersInfo]))
      )
    case SwitchProvider =>
      Operation(
        id = Operation.Id("agent_provider_switch"),
        summary = Operation.Summary(
          "switch one AI provider on or off (plugins.<plugin>.enabled in the settings file), applied at once " +
            "without a restart; answers the providers' new standing"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.pair(
            Input
              .capture(path[ProvidersInfo.Name]("provider").description("a provider: anthropic, codex, …"))
              .at("api", "agents", "providers"),
            Input.body(Operation.json[ProvidersInfo.Switch])
          ),
          Output.body(Operation.json[ProvidersInfo])
        )
      )
