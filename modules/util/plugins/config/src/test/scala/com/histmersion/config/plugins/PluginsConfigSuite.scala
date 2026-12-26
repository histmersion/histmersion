package com.histmersion
package config.plugins

import kernel.boundary.config.NewtypeConfig.given
import plugin.api.{Credential, Files, Plugin, Processes, Registry, SecretVault, Settings}
import util.http.Url
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, Lineup, PluginSet}
import util.runtime.Plan

import hearth.kindlings.sconfigderivation.ConfigWriter
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.net.URL
import java.util.{Collections, Enumeration as JavaEnumeration}

import scala.jdk.CollectionConverters.*

final class PluginsConfigSuite extends FunSuite:
  private val loader: ClassLoader = getClass.getClassLoader
  private val probe = Plugin.Info(Plugin.Info.Id("zq-probe"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
  private val bare = Plugin.Info(Plugin.Info.Id("zq-bare"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  private def configured(user: String, environment: Map[String, String] = Map.empty): PluginsConfig =
    PluginsConfig.of(ConfigFactory.parseString(user), environment)

  private def block(user: String, environment: Map[String, String] = Map.empty): PluginBlock =
    configured(user, environment).block(probe, loader).fold(problems => fail(problems.toString), identity)

  test("the order is read as plugin ids; a value of another kind is a problem"):
    assertEquals(
      configured("histmersion.plugins.order = [zq-b, zq-a]").order,
      Right(Vector(Plugin.Info.Id("zq-b"), Plugin.Info.Id("zq-a")))
    )
    assertEquals(configured("").order, Right(Vector.empty))
    assertEquals(
      configured("histmersion.plugins.order { a = 1 }").order,
      Left(NonEmptyVector.one(PluginSet.Problem.UnreadableOrder))
    )

  test("a change inside plugins' blocks rebuilds only those plugins; the order or anything else rebuilds all"):
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins.zq-a.endpoint"), Plan.Key("histmersion.plugins.zq-b"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("zq-a"), Plugin.Info.Id("zq-b")))
    )
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins.zq-a.endpoint"), Plan.Key("histmersion.plugins.order"))),
      PluginSet.Rebuild.Everything
    )
    assertEquals(PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins"))), PluginSet.Rebuild.Everything)
    assertEquals(PluginsConfig.rebuild(Set(Plan.Key("histmersion.http.user-agent"))), PluginSet.Rebuild.Everything)
    assertEquals(PluginsConfig.rebuild(Set.empty), PluginSet.Rebuild.Everything)
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins.\"zq-c\".key"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("zq-c")))
    )

  test("a host setting a first-party plugin reads rebuilds the plugins that read it, with any plugin block named"):
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.acquire.arxiv.url"))),
      PluginSet.Rebuild.Only(
        Set(
          Plugin.Info.Id("archive-org"),
          Plugin.Info.Id("oa-unpaywall"),
          Plugin.Info.Id("oa-core"),
          Plugin.Info.Id("oa-openalex"),
          Plugin.Info.Id("pmc"),
          Plugin.Info.Id("arxiv"),
          Plugin.Info.Id("oa-landing")
        )
      )
    )
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins.oa-unpaywall.contact-email"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("oa-unpaywall"), Plugin.Info.Id("oa-landing")))
    )
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.acquire.chain"), Plan.Key("histmersion.limits.search"))),
      PluginSet.Rebuild.Everything
    )
    assert(PluginsConfig.keys.contains(Plan.Key("histmersion.acquire")))
    assert(PluginsConfig.keys.contains(Plan.Key("histmersion.plugins")))

  test("a first-party plugin reads the host's settings it is given under their own keys; its block wins"):
    val arxiv = Plugin.Info(Plugin.Info.Id("arxiv"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
    val root = "histmersion.acquire.arxiv.url = \"https://arxiv.example\"\nhistmersion.limits.search = 7"
    val read = PluginsConfig.of(ConfigFactory.parseString(root), Map.empty).block(arxiv, loader)
    assertEquals(
      read.map(_.text(Settings.Key("acquire.arxiv.url"))),
      Right(Right(Some(Settings.Text("https://arxiv.example"))))
    )
    assertEquals(read.map(_.text(Settings.Key("limits.search"))), Right(Right(None)))
    assertEquals(read.map(_.unknown), Right(Vector.empty))
    val other = PluginsConfig.of(ConfigFactory.parseString(root), Map.empty).block(probe, loader)
    assertEquals(other.map(_.text(Settings.Key("acquire.arxiv.url"))), Right(Right(None)))

  test("the user's block wins over the plugin's defaults, which read the environment"):
    val read = block(
      "histmersion.plugins.zq-probe { per-host = 5 }",
      Map("ZQ_PROBE_ENDPOINT" -> "https://zq.example/env")
    )
    assertEquals(read.enabled, Right(true))
    assertEquals(read.number(Settings.Key("per-host")), Right(Some(Settings.Number(5L))))
    assertEquals(read.text(Settings.Key("endpoint")), Right(Some(Settings.Text("https://zq.example/env"))))
    assertEquals(read.texts(Settings.Key("names")), Right(Vector(Settings.Text("one"), Settings.Text("two"))))
    assertEquals(read.number(Settings.Key("limits.burst")), Right(Some(Settings.Number(3L))))
    assertEquals(read.flag(Settings.Key("absent")), Right(None))
    assertEquals(read.texts(Settings.Key("absent")), Right(Vector.empty))
    assertEquals(read.text(Settings.Key("api-key")), Right(None))

  test("lent host values beat first-party defaults while explicit plugin values still win"):
    val media = Plugin.Info(Plugin.Info.Id("media-met"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
    def candidates(text: String) =
      configured(text).block(media, loader).map(_.number(Settings.Key("media.met.candidates")))
    assertEquals(candidates(""), Right(Right(Some(Settings.Number(20)))))
    assertEquals(candidates("histmersion.media.met.candidates = 7"), Right(Right(Some(Settings.Number(7)))))
    assertEquals(
      candidates("histmersion.media.met.candidates = 7\nhistmersion.plugins.media-met.media.met.candidates = 8"),
      Right(Right(Some(Settings.Number(8))))
    )

  test("a value of the wrong kind is Invalid naming its key; a key the defaults do not name is unknown"):
    val read = block("histmersion.plugins.zq-probe { per-host = many, perhost = 3, limits.brust = 1 }")
    assertEquals(
      read.number(Settings.Key("per-host")),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("per-host")))
    )
    assertEquals(read.unknown, Vector(Settings.Key("limits.brust"), Settings.Key("perhost")))

  test("a plugin without defaults or a user block is disabled; enabled of another kind is a problem"):
    val plain = configured("").block(bare, loader).fold(problems => fail(problems.toString), identity)
    assertEquals(plain.enabled, Right(false))
    val mistyped =
      configured("histmersion.plugins.zq-bare.enabled = sometimes")
        .block(bare, loader)
        .fold(problems => fail(problems.toString), identity)
    assertEquals(
      mistyped.enabled,
      Left(NonEmptyVector.one(PluginSet.Problem.Unreadable(Plugin.Info.Id("zq-bare"), Settings.Key("enabled"))))
    )

  test("a switch written as text, as an environment variable substitutes it, reads as HOCON's booleans"):
    def enabled(text: String) =
      configured(s"histmersion.plugins.zq-bare.enabled = \"$text\"")
        .block(bare, loader)
        .fold(problems => fail(problems.toString), identity)
        .enabled
    assertEquals(enabled("false"), Right(false))
    assertEquals(enabled("off"), Right(false))
    assertEquals(enabled("true"), Right(true))
    assertEquals(
      enabled("maybe"),
      Left(NonEmptyVector.one(PluginSet.Problem.Unreadable(Plugin.Info.Id("zq-bare"), Settings.Key("enabled"))))
    )

  test("the credentials a plugin asks for are references: the environment, a literal, or a vault"):
    val read = block(
      """histmersion.plugins.zq-probe {
        |  api-key = "env:HISTMERSION_PLUGIN_SECRET_ZQ_PROBE_KEY"
        |  plain-key = "value:zq-literal"
        |  vault-key = "zq-vault:entry/one"
        |}""".stripMargin,
      Map("HISTMERSION_PLUGIN_SECRET_ZQ_PROBE_KEY" -> "zq-secret")
    )
    assertEquals(read.asked.map(_.isEmpty), Right(true))
    assertEquals(
      read.credential(Settings.Key("api-key")),
      Right(Some(Credential(Credential.Setting("api-key"))))
    )
    val _ = read.credential(Settings.Key("plain-key"))
    val _ = read.credential(Settings.Key("vault-key"))
    assertEquals(read.credential(Settings.Key("absent")), Right(None))
    val asked = read.asked.fold(problems => fail(problems.toString), identity)
    assertEquals(
      asked.keySet,
      Set(Credential.Setting("api-key"), Credential.Setting("plain-key"), Credential.Setting("vault-key"))
    )
    assertEquals(
      asked.get(Credential.Setting("vault-key")),
      Some(PluginSet.Reference.Vault(Registry.Id("zq-vault"), SecretVault.Reference("entry/one")))
    )
    assert(holds(asked.get(Credential.Setting("plain-key")), SecretVault.Revealed("zq-literal")))
    assert(holds(asked.get(Credential.Setting("api-key")), SecretVault.Revealed("zq-secret")))

  test("the former oa-index is a plugin like any unknown one: it sets nothing for oa-core and the order notes it"):
    val formerIndex = Plugin.Info.Id("oa-index")
    val core = Plugin.Info(Plugin.Info.Id("oa-core"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
    val config = configured(
      """histmersion.plugins {
        |  order = [oa-index]
        |  oa-index { enabled = true, api-key = "env:HISTMERSION_PLUGIN_SECRET_ZQ_CORE" }
        |}""".stripMargin,
      Map("HISTMERSION_PLUGIN_SECRET_ZQ_CORE" -> "zq-core-secret")
    )
    val read = config.block(core, loader).fold(problems => fail(problems.toString), identity)
    assertEquals(read.enabled, Right(false))
    assertEquals(read.credential(Settings.Key("api-key")), Right(None))
    assertEquals(read.unknown, Vector.empty)
    val order = config.order.fold(problems => fail(problems.toString), identity)
    assertEquals(order, Vector(formerIndex))
    assertEquals(
      Lineup.of(Vector(core), order, Plugin.Spi.current),
      Lineup(Vector(core), Vector(PluginSet.Problem.NotInstalled(formerIndex)))
    )
    assertEquals(config.configured, Vector(formerIndex))

  test("the configured blocks are every plugin id under histmersion.plugins but the order, sorted"):
    assertEquals(
      configured(
        """histmersion.plugins {
          |  order = [zq-b]
          |  zq-b.enabled = false
          |  zq-a { api-key = "value:x" }
          |}""".stripMargin
      ).configured,
      Vector(Plugin.Info.Id("zq-a"), Plugin.Info.Id("zq-b"))
    )
    assertEquals(configured("").configured, Vector.empty)
    assertEquals(configured("histmersion.plugins.order = [zq-a]").configured, Vector.empty)

  test("a grants or defaults file another jar on the class path also carries is refused, never picked first"):
    val shadowed = new ClassLoader(loader):
      override def getResources(name: String): JavaEnumeration[URL] =
        val found = loader.getResources(name).asScala.toVector
        Collections.enumeration((found ++ found).asJava)
    assertEquals(
      configured("").grants(probe, shadowed),
      Left(NonEmptyVector.one(PluginSet.Problem.UnreadableGrants(Plugin.Info.Id("zq-probe"))))
    )
    assertEquals(
      configured("").block(probe, shadowed).left.map(_.toVector),
      Left(Vector(PluginSet.Problem.UnreadableDefaults(Plugin.Info.Id("zq-probe"))))
    )
    assert(configured("").grants(probe, loader).isRight)

  test("grants that reach outside await the owner's approval of their digest; approving lets them in"):
    val awaiting = configured("").approval(probe, loader)
    val digest = awaiting match
      case Right(Grants.Approval.Awaiting(found))    => found
      case Right(Grants.Approval.Approved) | Left(_) => fail("expected grants awaiting approval")
    val written = ConfigWriter[Grants.Digest].to(digest).unwrapped.toString
    assertEquals(written.length, 64)
    assertEquals(
      configured(s"histmersion.plugin-host.approved-grants.zq-probe = \"$written\"").approval(probe, loader),
      Right(Grants.Approval.Approved)
    )
    assertEquals(
      configured("histmersion.plugin-host.approved-grants.zq-probe = \"0000\"").approval(probe, loader),
      Right(Grants.Approval.Awaiting(digest))
    )
    assertEquals(
      PluginsConfig.approving(ConfigFactory.empty, Map.empty).approval(probe, loader),
      Right(Grants.Approval.Approved)
    )
    val unlisted = Plugin.Info(Plugin.Info.Id("zq-unlisted"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
    assertEquals(configured("").approval(unlisted, loader), Right(Grants.Approval.Approved))

  test("the grants are the jar's manifest, never the user's settings; a manifest of another shape is a problem"):
    assertEquals(
      configured("histmersion.plugins.zq-probe.hosts = [\"evil.example\"]").grants(probe, loader),
      Right(
        Grants(
          Vector(Url.Host("api.zq.example"), Url.Host("*.mirror.zq.example")),
          Vector(Files.Root("library-path")),
          Vector(Processes.Tool("zqdb")),
          Vector(Grants.Extension.SecretVaults)
        )
      )
    )
    assertEquals(
      configured("").grants(bare, loader),
      Left(NonEmptyVector.one(PluginSet.Problem.UnreadableGrants(Plugin.Info.Id("zq-bare"))))
    )
    val unlisted = Plugin.Info(Plugin.Info.Id("zq-unlisted"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
    assertEquals(configured("").grants(unlisted, loader), Right(Grants.none))

  test("an env: reference names only a plugin secret variable or one the host lists, never the server's own"):
    val environment = Map(
      "HISTMERSION_DB_PASS" -> "db-secret",
      "ZQ_LISTED" -> "listed-secret",
      "HISTMERSION_PLUGIN_SECRET_" -> "bare-prefix"
    )
    val read = block(
      """histmersion.plugin-host.secret-variables = ["ZQ_LISTED"]
        |histmersion.plugins.zq-probe {
        |  api-key = "env:HISTMERSION_DB_PASS"
        |  plain-key = "env:ZQ_LISTED"
        |  vault-key = "env:HISTMERSION_PLUGIN_SECRET_"
        |}""".stripMargin,
      environment
    )
    val _ = read.credential(Settings.Key("api-key"))
    val _ = read.credential(Settings.Key("plain-key"))
    val _ = read.credential(Settings.Key("vault-key"))
    assertEquals(
      read.asked.left.map(_.toVector),
      Left(
        Vector(
          PluginSet.Problem.Unpassable(
            Plugin.Info.Id("zq-probe"),
            Settings.Key("api-key"),
            PluginSet.Variable("HISTMERSION_DB_PASS")
          ),
          PluginSet.Problem.Unpassable(
            Plugin.Info.Id("zq-probe"),
            Settings.Key("vault-key"),
            PluginSet.Variable("HISTMERSION_PLUGIN_SECRET_")
          )
        )
      )
    )

  test("an unset variable and a value that is no reference are problems naming the key"):
    val read = block(
      """histmersion.plugins.zq-probe { api-key = "env:HISTMERSION_PLUGIN_SECRET_ZQ_UNSET", plain-key = "just-a-key" }"""
    )
    val _ = read.credential(Settings.Key("api-key"))
    val _ = read.credential(Settings.Key("plain-key"))
    assertEquals(
      read.asked.left.map(_.toVector),
      Left(
        Vector(
          PluginSet.Problem.Unset(
            Plugin.Info.Id("zq-probe"),
            Settings.Key("api-key"),
            PluginSet.Variable("HISTMERSION_PLUGIN_SECRET_ZQ_UNSET")
          ),
          PluginSet.Problem.NoReference(Plugin.Info.Id("zq-probe"), Settings.Key("plain-key"))
        )
      )
    )

  test("event catalogue host settings rebuild precisely their readers"):
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.events.gvp.page-size"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("events-gvp")))
    )
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.events.noaa.url"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("events-noaa")))
    )
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.events.wikidata.classes"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("events-wikidata")))
    )
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.events.min-year"))),
      PluginSet.Rebuild.Only(
        Set(Plugin.Info.Id("events-gvp"), Plugin.Info.Id("events-noaa"), Plugin.Info.Id("events-wikidata"))
      )
    )
    assertEquals(FirstPartySettings.of(Plugin.Info.Id("gazetteer-awmc")), None)
    val root = ConfigFactory.parseString(
      "histmersion.events.gvp.page-size = 7\nhistmersion.events.min-year = -9700\nhistmersion.events.noaa.page-size = 99"
    )
    val fallback = FirstPartySettings.of(Plugin.Info.Id("events-gvp")).getOrElse(fail("no settings")).fallback(root)
    assertEquals(fallback.getInt("events.gvp.page-size"), 7)
    assertEquals(fallback.getInt("events.min-year"), -9700)
    assert(!fallback.hasPath("events.noaa"))

  private def holds(reference: Option[PluginSet.Reference], expected: SecretVault.Revealed): Boolean =
    reference.exists {
      case PluginSet.Reference.Revealed(secret) => secret.verifies(expected)(_ == _)
      case PluginSet.Reference.Vault(_, _)      => false
    }

  test("media settings rebuild all ten readers while a plugin key targets only its owner"):
    val ids = Set(
      "media-wikidata",
      "media-depicts",
      "media-met",
      "media-cleveland",
      "media-aic",
      "media-loc",
      "media-pleiades",
      "media-opencontext",
      "media-smithsonian",
      "media-europeana"
    ).map(Plugin.Info.Id.of)
    assertEquals(PluginsConfig.rebuild(Set(Plan.Key("histmersion.media.max-bytes"))), PluginSet.Rebuild.Only(ids))
    assertEquals(
      PluginsConfig.rebuild(Set(Plan.Key("histmersion.plugins.media-met.enabled"))),
      PluginSet.Rebuild.Only(Set(Plugin.Info.Id("media-met")))
    )
    val fallback = FirstPartySettings
      .of(Plugin.Info.Id("media-met"))
      .get
      .fallback(ConfigFactory.parseString("histmersion.media.max-bytes = 700\nhistmersion.acquire.default-limit = 10"))
    assertEquals(fallback.getInt("media.max-bytes"), 700)
    assert(!fallback.hasPath("acquire"))
