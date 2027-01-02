package com.histmersion
package domain.automation.models

import api.automation.models.{ModelsInfo, ProvidersInfo}
import domain.automation.agents.AgentRole
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import operations.grant.{Authorizer, Grant}
import util.database.SharedMemory
import util.nonempty.NonEmptyVector
import util.runtime.Live

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class ProviderSwitchControllersSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)

  private val defaults = ModelSettings.Defaults(
    chains = ProviderStanding.inUse.map(role => role -> Chain.Spec.chain(Chain.Spec("local:zzModel"))).toMap,
    fallthrough = Set.empty,
    allowances = Right(Vector.empty),
    prices = Right(
      Map(
        ModelRef.Model("zzModel") -> Price(
          input = Price.Rate.of(BigDecimal(0)),
          output = Price.Rate.of(BigDecimal(0)),
          cacheRead = None,
          cacheWrite = None
        )
      )
    )
  )

  private val budgets = Budgets(
    dailyUsd = Budgets.Usd.of(BigDecimal(10)),
    monthlyUsd = Budgets.Usd.of(BigDecimal(150)),
    run = Budgets.PerRun(Budgets.Usd.of(BigDecimal(2)), Usage.Tokens.of(400_000L)),
    cacheRead = ReservingClient.Weight.of(BigDecimal("0.1")),
    overhead = Usage.Tokens.of(1024L)
  )

  private val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).getOrElse(fail("floors"))

  private val plans = PlanRefresh.Settings(
    claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
    chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
    default = PlanFloors.Floor.of(10),
    margin = PlanFloors.Floor.of(10),
    gap = PlanRefresh.Seconds(600L),
    poll = PlanRefresh.Seconds(60L),
    cooldown = PlanRefresh.Seconds(3_600L)
  )

  final private class Switchable extends ModelClients, ProviderSwitchControllers.Switches:
    private val local = AtomicReference[ProviderStanding.State](ProviderStanding.State.On)
    private val writes: AtomicReference[Vector[(ModelClients.PluginName, ProviderStanding.State)]] =
      AtomicReference(Vector.empty)
    def written: Vector[(ModelClients.PluginName, ProviderStanding.State)] = writes.get()

    def switched(plugin: ModelClients.PluginName, state: ProviderStanding.State)(using
        Granted.SettingsWrite,
        Granted.SettingsAdmin
    ): Either[Problems, Unit] =
      val _ = writes.updateAndGet(_ :+ (plugin -> state))
      Right(local.set(state))

    def client(model: ModelRef): Either[Problems, ModelClient] =
      if local.get() == ProviderStanding.State.Off then
        Left(NonEmptyVector.one(ModelClients.Problem.SwitchedOff(model, ModelClients.PluginName("ai-local"))))
      else
        Right(new ModelClient:
          def ref: ModelRef = model
          def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
          def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
            Left(NonEmptyVector.one(ModelClients.Problem.Limited(model, None))))

    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(
      Vector(
        ModelClients.Provider(
          ModelRef.Provider("local"),
          ModelClients.PluginName("ai-local"),
          ModelClients.Title("Local models"),
          ModelClients.Title(""),
          Set.empty,
          if local.get() == ProviderStanding.State.On then ModelClients.State.Registered
          else ModelClients.State.SwitchedOff
        )
      )
    )
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
    def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
      Right(ModelClients.Doctor(ref, Vector.empty, Vector.empty))

  private def controllers(clients: Switchable): ProviderSwitchControllers =
    val saved = ModelSettingsService.InMemory(SharedMemory().cell(ModelSettings.none))
    val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
    val spending = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] =
        saved.saved.flatMap(settings => Spending.of(budgets, PlanPool.Logins.plans, settings, defaults))
    val picker = ModelPicker(
      clients,
      spending,
      Admissions.of(Vector.empty, Vector.empty),
      PlanRefresh(pools, PlanRefresh.Reader.none, Live.fixed(plans), clock),
      ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)),
      clock
    )
    ProviderSwitchControllers(saved, Live.fixed(defaults), picker, clients, clients)

  private def admin(grants: Set[Grant.Name]): Authorizer = Authorizer(new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = grants)

  private def switch(
      controller: ProviderSwitchControllers,
      authorizer: Authorizer,
      provider: ProvidersInfo.Name,
      on: ProvidersInfo.On
  ): Either[Problems, ProvidersInfo] =
    authorizer
      .lend(Grant.SettingsAdmin, Principal.Local)(
        authorizer
          .lend(Grant.SettingsWrite, Principal.Local)(controller.switched(provider, ProvidersInfo.Switch(on)))
          .flatten
      )
      .flatten

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val everything = admin(Set(Grant.SettingsRead.name, Grant.SettingsWrite.name, Grant.SettingsAdmin.name))

  test("with its provider on every role runs its model; switched off, none is usable and each says why"):
    val clients = Switchable()
    val controller = controllers(clients)
    val on = ok(controller.standing)
    assertEquals(on.noneUsable, ProvidersInfo.NoneUsable(literal = false))
    assertEquals(on.roles.map(_.standing).distinct, Vector(ProvidersInfo.Standing.Runs))
    assertEquals(on.roles.flatMap(_.model).distinct, Vector(ModelsInfo.Model("local:zzModel")))
    assert(!on.roles.exists(_.role == ModelsInfo.Role("probe")), on.toString)
    val off = ok(switch(controller, everything, ProvidersInfo.Name("local"), ProvidersInfo.On(literal = false)))
    assertEquals(clients.written, Vector(ModelClients.PluginName("ai-local") -> ProviderStanding.State.Off))
    assertEquals(off.noneUsable, ProvidersInfo.NoneUsable(literal = true))
    assertEquals(off.providers.map(_.state), Vector(ProvidersInfo.State.Off))
    assertEquals(off.roles.map(_.standing).distinct, Vector(ProvidersInfo.Standing.Unusable))
    assertEquals(off.roles.flatMap(_.notReady.map(_.reason)).distinct, Vector(ProvidersInfo.Reason.Off))
    assertEquals(off.changes, Vector(ProvidersInfo.Text("local switched off")))
    val back = ok(switch(controller, everything, ProvidersInfo.Name("local"), ProvidersInfo.On(literal = true)))
    assertEquals(back.noneUsable, ProvidersInfo.NoneUsable(literal = false))
    assertEquals(back.roles.map(_.standing).distinct, Vector(ProvidersInfo.Standing.Runs))

  test("switching needs settings.admin beside settings.write, and an unknown provider is not found"):
    val clients = Switchable()
    val controller = controllers(clients)
    val writer = admin(Set(Grant.SettingsRead.name, Grant.SettingsWrite.name))
    assertEquals(
      switch(controller, writer, ProvidersInfo.Name("local"), ProvidersInfo.On(literal = false)).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(Principal.Local, Grant.SettingsAdmin.name)))
    )
    assertEquals(clients.written, Vector.empty)
    assertEquals(
      switch(controller, everything, ProvidersInfo.Name("nobody"), ProvidersInfo.On(literal = true)).left
        .map(_.toVector.map(_.outcome)),
      Left(Vector(Outcome.NotFound))
    )

  test("law: no provider usable holds exactly when every role in use is unusable"):
    val roles = ProviderStanding.inUse
    val unusable = roles.map(role => role -> Right(Chain.Choice.Unusable(Vector.empty)))
    assertEquals(ProviderStanding.of(Vector.empty, unusable).use, ProviderStanding.Use.NoneUsable)
    val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("zzModel"))
    roles.indices.foreach { index =>
      val one = unusable.updated(index, roles(index) -> Right(Chain.Choice.Picked(ref, Vector.empty)))
      assertEquals(ProviderStanding.of(Vector.empty, one).use, ProviderStanding.Use.SomeUsable)
      val waiting =
        unusable.updated(
          index,
          roles(index) -> Right(Chain.Choice.Exhausted(Vector.empty, None, Vector.empty, Chain.PlanBlocked.Clear))
        )
      assertEquals(ProviderStanding.of(Vector.empty, waiting).use, ProviderStanding.Use.SomeUsable)
    }
    assertEquals(
      ProviderStanding
        .read(
          Chain.Passed(
            ref,
            Chain.Why
              .Unready(NonEmptyVector.one(ModelClients.Problem.SwitchedOff(ref, ModelClients.PluginName("ai-local"))))
          )
        )
        .why,
      ProviderStanding.NotReady.Off(ModelClients.PluginName("ai-local"))
    )
    assertEquals(roles.contains(AgentRole.Probe), false)
