package com.histmersion
package api.samples

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.autopilot.AutopilotInfo
import api.automation.floor.FloorView
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.models.ModelsInfo
import api.automation.scheduler.SchedulerInfo
import api.basemap.Basemap
import api.catalogue.events.Event
import api.catalogue.places.Place
import api.jobs.JobPage
import api.library.citations.Graph
import api.library.search.{Search, Spot}
import api.media.pictures.Picture
import api.personal.Seen
import api.samples.automation.AutomationSamples
import api.samples.basemap.BasemapSamples
import api.samples.catalogue.CatalogueSamples
import api.samples.jobs.JobsSamples
import api.samples.library.LibrarySamples
import api.samples.media.MediaSamples
import api.samples.personal.PersonalSamples
import api.samples.research.ResearchSamples
import api.research.articles.Listing
import api.samples.settings.SettingsSamples
import api.settings.{Page, Written}
import api.settings.instance.{Info, Session, UiConfig}
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonValueCodec}
import munit.FunSuite

final class WireSampleSuite extends FunSuite:
  private def roundTrips[T](sample: T)(using codec: JsonValueCodec[T]): Unit =
    assertEquals(readFromString[T](WireSample.Text.of(sample).shown), sample)

  test("every exported sample has a file of its own"):
    val files = WireSample.all.map(_.file.shown)
    assertEquals(files.distinct, files)
    assert(files.forall(file => file.nonEmpty && !file.startsWith("/") && !file.contains("..")), files)

  test("every exported sample is the codec's own JSON, ending in a newline"):
    WireSample.all.foreach(sample => assert(sample.json.shown.endsWith("}\n"), sample.file.shown))

  test("the automation samples read back as written"):
    roundTrips[RunInfo.Listed](AutomationSamples.listed)
    roundTrips[RunInfo.Detail](AutomationSamples.detail)
    roundTrips[AutopilotInfo](AutomationSamples.autopilot)
    roundTrips[Approval.Page](AutomationSamples.approvals)
    roundTrips[Approval.Digest](AutomationSamples.digest)
    roundTrips[ManagerInfo.List](AutomationSamples.managers)
    roundTrips[ManagerInfo.Detail](AutomationSamples.managerDetail)
    roundTrips[SchedulerInfo](AutomationSamples.scheduler)
    roundTrips[SchedulerInfo.Focus](AutomationSamples.focus)
    roundTrips[FloorView](AutomationSamples.floor)
    roundTrips[Goal.List](AutomationSamples.goals)

  test("the settings, basemap, library, catalogue and media samples read back as written"):
    roundTrips[UiConfig](SettingsSamples.uiConfig)
    roundTrips[Session](SettingsSamples.session)
    roundTrips[Info](SettingsSamples.info)
    roundTrips[Page](SettingsSamples.page)
    roundTrips[Written](SettingsSamples.written)
    roundTrips[Basemap.Status](BasemapSamples.status)
    roundTrips[Spot.Page](LibrarySamples.spots)
    roundTrips[Graph](LibrarySamples.graph)
    roundTrips[Search.Found](LibrarySamples.found)
    roundTrips[Event.Geo.List](CatalogueSamples.eventsGeo)
    roundTrips[Event.Entry](CatalogueSamples.event)
    roundTrips[Event.Page](CatalogueSamples.eventsPage)
    roundTrips[Place.Hit](CatalogueSamples.placeHit)
    roundTrips[Picture.Facets](MediaSamples.facets)
    roundTrips[Picture.Page](MediaSamples.picturesPage)
    roundTrips[ModelsInfo.AllowanceStatus](AutomationSamples.allowance)
    roundTrips[Seen.Counters](PersonalSamples.counters)
    roundTrips[JobPage](JobsSamples.page)
    roundTrips[Listing](ResearchSamples.listing)

  test("a variant changes only the field it names"):
    val done = AutomationSamples.runIn(RunInfo.Status("done"))
    assertEquals(done.status, RunInfo.Status("done"))
    assertEquals(AutomationSamples.runIn(AutomationSamples.run.status), AutomationSamples.run)
    assertEquals(AutomationSamples.autopilotIn(AutomationSamples.autopilot.mode), AutomationSamples.autopilot)
    assertEquals(AutomationSamples.autopilotPaused.mode, AutopilotInfo.Mode("pause"))
    assertEquals(AutomationSamples.autopilotPaused.goals, AutomationSamples.autopilot.goals)
    val manager = AutomationSamples.manager
    assertEquals(
      AutomationSamples.managerOf(
        id = manager.id,
        state = manager.state,
        goal = manager.goal,
        done = ManagerInfo.Count(1),
        total = manager.counts.total
      ),
      manager
    )
    val approval = AutomationSamples.approval
    assertEquals(
      AutomationSamples.approvalOf(
        id = approval.id,
        kind = approval.kind,
        createdAt = approval.createdAt,
        state = approval.state
      ),
      approval
    )
    assertEquals(
      AutomationSamples.roleChainOf(AutomationSamples.roleChain.models.map(_.model)),
      AutomationSamples.roleChain
    )
    assertEquals(SettingsSamples.pageWith(SettingsSamples.field), SettingsSamples.page)
