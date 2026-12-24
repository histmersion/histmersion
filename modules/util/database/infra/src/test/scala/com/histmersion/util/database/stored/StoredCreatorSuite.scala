package com.histmersion.util.database.stored

import com.histmersion.domain.kernel.creator.Creator
import munit.FunSuite

final class StoredCreatorSuite extends FunSuite:
  private val enricher = Creator.Agent.Model(
    definition = Creator.Definition("enricher"),
    provider = Creator.Provider("anthropic"),
    model = Creator.LanguageModel("claude-opus-5-5")
  )

  test("the documents the current app and its migrations wrote read as their creators"):
    val documents = Vector(
      """{"kind": "unknown"}""" -> Creator.Unknown(None),
      """{"kind":"unknown","job":"0193f1c4"}""" -> Creator.Unknown(Some(Creator.Job("0193f1c4"))),
      """{"kind": "manual"}""" -> Creator.Manual(Creator.Part.Unrecorded),
      """{"kind":"manual","surface":"web"}""" -> Creator.Manual(Creator.Part.Known(Creator.Surface.Web)),
      """{"kind":"unattributed","surface":"mcp"}""" -> Creator.Unattributed(Creator.Surface.Mcp),
      """{"kind": "automated", "plugin": "engine", "workflow": "scheduler", "agent": {"kind": "code"}, "surface": "internal"}""" ->
        Creator.Automated(
          plugin = Creator.Part.Known(Creator.Plugin("engine")),
          workflow = Creator.Part.Known(Creator.Workflow("scheduler")),
          agent = Creator.Part.Known(Creator.Agent.Code),
          surface = Creator.Part.Known(Creator.Surface.Internal)
        ),
      """{"kind": "automated", "workflow": "enrich-source", "surface": "internal"}""" ->
        Creator.Automated(
          plugin = Creator.Part.Unrecorded,
          workflow = Creator.Part.Known(Creator.Workflow("enrich-source")),
          agent = Creator.Part.Unrecorded,
          surface = Creator.Part.Known(Creator.Surface.Internal)
        ),
      """{"kind":"automated","surface":"rest","agent":{"kind":"model","definition":"enricher","provider":"anthropic","model":"claude-opus-5-5"}}""" ->
        Creator.Automated(
          plugin = Creator.Part.Unrecorded,
          workflow = Creator.Part.Unrecorded,
          agent = Creator.Part.Known(enricher),
          surface = Creator.Part.Known(Creator.Surface.Rest)
        ),
      """{"kind":"automated","agent":{"kind":"model","definition":"enricher"}}""" ->
        Creator.Automated(
          plugin = Creator.Part.Unrecorded,
          workflow = Creator.Part.Unrecorded,
          agent = Creator.Part.Known(Creator.Agent.RunModels(Some(Creator.Definition("enricher")))),
          surface = Creator.Part.Unrecorded
        )
    )
    documents.foreach((document, creator) => assertEquals(StoredCreator.read(document), Some(creator), document))

  test("every creator is written as a document that reads back as itself"):
    val creators = Vector[Creator](
      Creator.Unknown(None),
      Creator.Unknown(Some(Creator.Job("412"))),
      Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
      Creator.Manual(Creator.Part.Unrecorded),
      Creator.Unattributed(Creator.Surface.Rest),
      Creator.Automated(
        plugin = Creator.Part.Known(Creator.Plugin("engine")),
        workflow = Creator.Part.Known(Creator.Workflow("managers")),
        agent = Creator.Part.Known(enricher),
        surface = Creator.Part.Known(Creator.Surface.Internal)
      ),
      Creator.Automated(
        plugin = Creator.Part.Unrecorded,
        workflow = Creator.Part.Unrecorded,
        agent = Creator.Part.Known(Creator.Agent.RunModels(None)),
        surface = Creator.Part.Unrecorded
      )
    )
    creators.foreach(creator => assertEquals(StoredCreator.read(StoredCreator.written(creator)), Some(creator)))

  test("a creator naming any AI provider the plugin registry admits, gone or not, round-trips"):
    val providers =
      Vector(
        Creator.Provider("1min"),
        Creator.Provider("zq-gone"),
        Creator.Provider("codex"),
        Creator.Provider("old_style")
      )
    providers.foreach { provider =>
      val creator = Creator.Automated(
        plugin = Creator.Part.Unrecorded,
        workflow = Creator.Part.Unrecorded,
        agent = Creator.Part.Known(
          Creator.Agent.Model(Creator.Definition("enricher"), provider, Creator.LanguageModel("m"))
        ),
        surface = Creator.Part.Known(Creator.Surface.Internal)
      )
      assertEquals(StoredCreator.read(StoredCreator.written(creator)), Some(creator), creator.toString)
    }

  test("a written document names every field, an unrecorded part as null"):
    assertEquals(
      StoredCreator.written(Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))),
      """{"kind":"manual","surface":"cli","plugin":null,"workflow":null,"agent":null,"job":null}"""
    )

  test("a document no creator reads from is refused, never read as an unknown creator"):
    val refused = Vector(
      "",
      "null",
      """"manual"""",
      """{}""",
      """{"kind": "robot"}""",
      """{"kind": "Manual"}""",
      """{"kind": "manual", "surface": "telegraph"}""",
      """{"kind": "manual", "plugin": "engine"}""",
      """{"kind": "unattributed"}""",
      """{"kind": "unknown", "surface": "cli"}""",
      """{"kind": "automated", "workflow": "Enrich Source"}""",
      """{"kind": "automated", "agent": {"kind": "person"}}""",
      """{"kind": "automated", "agent": {"kind": "model", "provider": "anthropic"}}""",
      """{"kind": "automated", "agent": {"kind": "code", "model": "opus"}}"""
    )
    refused.foreach(document => assertEquals(StoredCreator.read(document), None, document))
