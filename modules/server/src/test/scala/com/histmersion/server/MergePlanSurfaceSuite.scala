package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import config.data.{BundlesConfig, MergeConfig}
import config.settings.Layers
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundleService,
  ContributedBundles,
  ManifestEncoding,
  MergeControllers,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  Session,
  StoredBundles,
  YamlResolution
}
import util.data.maintenance.Permit
import util.data.registry.Registry
import util.database.{Schema, SharedMemory}
import util.identity.{IdentityExchange, Origin, OriginService, Record}
import util.runtime.Live
import util.storage.{Files, Location}

import munit.FunSuite

import java.util.UUID

import scala.caps.SharedCapability

final class MergePlanSurfaceSuite extends FunSuite:
  final private class Site(val controller: MergeControllers^, val digest: WireBundle.Digest) extends SharedCapability
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def fixture(work: (Site^ -> Unit)^): Unit =
    val layers = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(error => fail(error.toString), identity)
    val bundleSettings = BundlesConfig.read(layers.resolved).fold(error => fail(error.toString), identity)
    val mergeSettings = MergeConfig.read(layers.resolved).fold(error => fail(error.toString), identity)
    val memory = SharedMemory()
    val permit = Permit()
    val registry = Registry.from(Vector.empty).fold(error => fail(error.toString), identity)
    val origin = Origin(
      Id.of[Origin](UUID(0L, 7L)),
      None,
      Record.Time.lift.carried(Bundle.Time.now(TestComposition.clock))
    )
    val origins = OriginService.InMemory(Some(origin))
    val codec = BundleEncoding.withManifests(ManifestEncoding())
    val source = ContributedBundles(registry, Vector.empty, origins, Schema.Version("116"), codec, bundleSettings.page)
    val archives = StoredBundles(
      Files.inMemory(Location.Bundles),
      source,
      bundleSettings,
      Schema.Version("116"),
      codec,
      TestComposition.clock
    )
    val bundles = BundleService.InMemory(archives, permit)
    val exported = accepted(bundles.create(Bundle.Scope(None))(using writeGrant))
    val foundation = MergeRule.Set.Foundation(
      origins,
      IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty)),
      MergeHistory.InMemory(memory.cell(MergeHistory.State.empty)),
      memory
    )
    val snapshots = accepted(MergeRule.Set.of(registry, Vector.empty, foundation))
    val planner = MergePlanner.InMemory(memory.cell(()), snapshots)
    val plans = MergePlans.InMemory(planner, snapshots, archives)
    val sessions = Session.Service.InMemory(memory.cell(Map.empty), TestComposition.clock, permit)
    val controller =
      MergeControllers(bundles, plans, sessions, YamlResolution(), Live.fixed(mergeSettings), ServerAnswers())
    work(Site(controller, WireBundle.Digest.lift.carried(exported.sha256)))

  private def request(digest: WireBundle.Digest): WireMerge.Plan.Request = WireMerge.Plan.Request(
    digest,
    resolutions = None,
    resolutionFile = None,
    resolve = None,
    editions = None,
    all = None
  )

  test("planning a kept native bundle is read-only and flags override file and supplied policies"):
    fixture { site =>
      val before = accepted(site.controller.session(site.digest)(using readGrant))
      val supplied = WireMerge.Resolution(Vector.empty, WireMerge.Policy(Some(WireMerge.Editions.Separate)), None)
      val asked = WireMerge.Plan.Request(
        site.digest,
        Some(supplied),
        Some(WireMerge.Resolution.Text("policy: {editions: merge}\nresolve: {}\n")),
        resolve = None,
        editions = Some(WireMerge.Editions.Separate),
        all = None
      )
      val first = accepted(site.controller.plan(asked)(using readGrant))
      assertEquals(first.ok, WireBundle.Ok.passed)
      assertEquals(first.changes, WireMerge.Count(0))
      assert(first.template.toString.contains("editions: separate"))
      val second = accepted(site.controller.plan(asked)(using readGrant))
      assertEquals(second.planHash, first.planHash)
      assertEquals(accepted(site.controller.session(site.digest)(using readGrant)), before)
    }

  test("a wrong bundle identity, malformed YAML and every malformed flag are refused before planning"):
    fixture { site =>
      val bad = WireMerge.Plan.Request(
        site.digest,
        resolutions = None,
        resolutionFile = Some(WireMerge.Resolution.Text("resolve: [")),
        resolve = Some(Vector(WireMerge.Resolution.Flag("broken"), WireMerge.Resolution.Flag("=keep-right"))),
        editions = None,
        all = None
      )
      assertEquals(site.controller.plan(bad)(using readGrant).swap.toOption.map(_.length), Some(3))
      val wrong = WireMerge.Plan.Request(
        site.digest,
        resolutions = None,
        resolutionFile = Some(WireMerge.Resolution.Text("bundle: 00000000-0000-0000-0000-000000000099\nresolve: {}\n")),
        resolve = None,
        editions = None,
        all = None
      )
      assert(site.controller.plan(wrong)(using readGrant).isLeft)
      assert(site.controller.plan(request(WireBundle.Digest("broken")))(using readGrant).isLeft)
    }
