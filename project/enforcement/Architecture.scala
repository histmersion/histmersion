package histmersion.enforcement

enum Target {
  case JVM, JS
}

enum PartKind(val id: String) {
  case Model extends PartKind("model")
  case Infra extends PartKind("infra")
  case Wire extends PartKind("wire")
  case Surface extends PartKind("surface")
  case Config extends PartKind("config")
  case Verified extends PartKind("verified")
  case Kernel extends PartKind("kernel")
  case Boundary extends PartKind("boundary")
  case Format extends PartKind("format")
  case Runtime extends PartKind("runtime")
  case Client extends PartKind("client")
  case PluginApi extends PartKind("plugin-api")
  case Upstream extends PartKind("upstream")
  case Plugin extends PartKind("plugin")
  case PluginTestkit extends PartKind("plugin-testkit")
  case PluginFixture extends PartKind("plugin-fixture")
  case PluginResolver extends PartKind("plugin-resolver")
  case CompilerPlugin extends PartKind("compiler-plugin")
  case Tool extends PartKind("tool")
  case ThirdParty extends PartKind("third-party")
}

final case class Area(
    name: String,
    sees: Seq[String],
    parts: Seq[PartKind],
    infraLibraries: Seq[Library]
) {
  def isUtil: Boolean = name.startsWith("util.")
  def short: String = name.stripPrefix("util.")
  def idPrefix: String = name.replace('.', '-')
  def directory: String = if isUtil then s"modules/util/$short" else s"modules/$name"
  def modelRoot: String = if isUtil then s"com.histmersion.util.$short" else s"com.histmersion.domain.$name"
  def wireRoot: String = s"com.histmersion.api.$short"
  def configRoot: String = s"com.histmersion.config.$short"
  def has(kind: PartKind): Boolean = parts.contains(kind)
}

final case class Part(
    id: String,
    kind: PartKind,
    area: String,
    roots: Seq[String],
    platform: Target,
    directory: String,
    sharedSources: Option[String],
    dependsOn: Seq[String],
    libraries: Seq[Library],
    allowed: Seq[Library],
    captureChecked: Boolean,
    rulesPlugin: Boolean,
    derivationScopes: Seq[String]
)

object Architecture {
  import PartKind.*
  import Libraries as L

  private val full = Seq(Model, Infra, Wire, Surface)

  val utilAreas: Seq[Area] = Seq(
    Area("util.database", Seq.empty, Seq(Model, Infra, Config), Seq(L.flyway, L.hikari, L.postgres)),
    Area("util.runtime", Seq("util.database"), Seq(Model, Infra), Seq.empty),
    Area("util.storage", Seq("util.runtime"), Seq(Model, Infra, Config), Seq.empty),
    Area("util.process", Seq("util.database", "util.runtime", "util.storage"), Seq(Model, Infra), Seq.empty),
    Area(
      "util.http",
      Seq("util.database", "util.runtime", "util.storage", "util.process"),
      Seq(Model, Infra, Config),
      Seq(L.sttpClient)
    ),
    Area(
      "util.log",
      Seq("util.database", "util.runtime", "util.storage", "util.process", "util.http"),
      full,
      Seq.empty
    ),
    Area(
      "util.identity",
      Seq("util.database", "util.runtime", "util.storage", "util.process", "util.http", "util.log"),
      full,
      Seq.empty
    ),
    Area(
      "util.jobs",
      Seq("util.database", "util.runtime", "util.storage", "util.process", "util.http", "util.log", "util.identity"),
      full :+ Verified,
      Seq.empty
    ),
    Area(
      "util.settings",
      Seq(
        "util.database",
        "util.runtime",
        "util.storage",
        "util.process",
        "util.http",
        "util.log",
        "util.identity",
        "util.jobs"
      ),
      full :+ Config,
      Seq.empty
    ),
    Area(
      "util.plugins",
      Seq("util.runtime", "util.http", "util.storage", "util.process", "util.settings", "util.log"),
      full :+ Config,
      Seq.empty
    ),
    Area("util.data", Seq.empty, full ++ Seq(Config, Verified), Seq.empty),
    Area("util.ocr", Seq.empty, full :+ Config, Seq.empty),
    Area("util.basemap", Seq.empty, full :+ Config, Seq.empty)
  )

  private def utilNamesBefore(area: String): Seq[String] =
    utilAreas.map(_.name).takeWhile(_ != area)

  private val utilNames: Seq[String] = utilAreas.map(_.name)

  val domainAreas: Seq[Area] = Seq(
    Area("automation", utilNames, full ++ Seq(Config, Verified), Seq.empty),
    Area("catalogue", utilNames :+ "automation", full :+ Config, Seq.empty),
    Area("media", utilNames ++ Seq("automation", "catalogue"), full :+ Config, Seq.empty),
    Area("library", utilNames ++ Seq("automation", "catalogue", "media"), full ++ Seq(Config, Verified), Seq.empty),
    Area(
      "research",
      utilNames ++ Seq("automation", "catalogue", "media", "library"),
      full ++ Seq(Config, Verified),
      Seq.empty
    ),
    Area("personal", utilNames, full :+ Config, Seq.empty)
  )

  val areas: Seq[Area] = utilAreas.map { area =>
    area.name match {
      case "util.data" | "util.ocr" | "util.basemap" => area.copy(sees = utilNamesBefore(area.name))
      case _                                         => area
    }
  } ++ domainAreas

  def area(name: String): Area = areas.find(_.name == name).get

  val infraMechanisms: Seq[String] = Seq("util.database", "util.storage", "util.process", "util.http", "util.plugins")

  val yamlWriters: Seq[String] = Seq("library", "research", "util.data", "automation")

  val rasterWriters: Seq[String] = Seq("util.basemap", "catalogue", "media")

  val geometryWriters: Seq[String] = Seq("catalogue", "media")

  private val modelLibraries = Seq(L.iron, L.optics, L.parser, L.chimney)
  private val modelAllowed = Seq(L.scala, L.iron, L.ox, L.optics, L.parser, L.chimney)
  private val wireLibraries =
    Seq(
      L.iron,
      L.jsoniter,
      L.jsonDerivation,
      L.schemaDerivation,
      L.ironIntegration,
      L.jsonAst,
      L.tapirCore,
      L.tapirJsoniter
    )
  private val wireAllowed = Seq(L.scala, L.iron, L.optics, L.parser) ++ wireLibraries
  private val infraAllowed =
    modelAllowed ++ Seq(L.magnum, L.postgres, L.hikari, L.jsoniter, L.jsonDerivation, L.ironIntegration, L.jsonAst)
  private val infraLibraries = Seq(L.magnum, L.jsoniter, L.jsonDerivation, L.ironIntegration, L.jsonAst, L.chimney)
  private val surfaceLibraries = Seq(L.chimney)
  private val configLibraries = Seq(L.sconfig, L.configDerivation, L.ironIntegration, L.chimney)

  private def id(area: Area, kind: PartKind): String = s"${area.idPrefix}-${kind.id}"

  private def jsId(jvmId: String): String = s"$jvmId-js"

  private def visible(area: Area, kind: PartKind): Seq[String] =
    area.sees.map(this.area).filter(_.has(kind)).map(id(_, kind))

  private def areaParts(area: Area): Seq[Part] = {
    val base = area.directory
    def part(
        kind: PartKind,
        roots: Seq[String],
        deps: Seq[String],
        libraries: Seq[Library],
        allowed: Seq[Library],
        scopes: Seq[String] = Seq.empty
    ): Part =
      Part(
        id(area, kind),
        kind,
        area.name,
        roots,
        Target.JVM,
        s"$base/${kind.id}",
        None,
        deps,
        libraries,
        allowed,
        captureChecked = true,
        rulesPlugin = true,
        derivationScopes = scopes
      )
    val verified = Option.when(area.has(Verified)) {
      part(
        Verified,
        Seq(s"${area.modelRoot}.verified"),
        "kernel-verified" +: visible(area, Verified),
        Seq.empty,
        Seq(L.scala)
      )
    }
    val model = part(
      Model,
      Seq(area.modelRoot),
      Seq("domain-kernel") ++ visible(area, Model) ++ verified.map(_.id) ++
        (if area.name == "util.plugins" then Seq("plugin-api") else Seq.empty),
      modelLibraries ++ (if area.name == "util.runtime" then Seq(L.ox) else Seq.empty),
      modelAllowed
    )
    val infra = Option.when(area.has(Infra)) {
      val mechanisms = area.sees.filter(infraMechanisms.contains).map(this.area).filter(_.has(Infra)).map(id(_, Infra))
      val implementation = part(
        Infra,
        Seq(area.modelRoot),
        Seq(model.id, "boundary-db", "boundary-json", "boundary-faults") ++
          (if area.name == "util.http" then Seq("boundary-http", "util-http-transport") else Seq.empty) ++ mechanisms ++
          (if area.name == "util.process" then Seq("util-process-launcher") else Seq.empty) ++
          (if area.name == "util.plugins" then Seq("util-plugins-host") else Seq.empty) ++
          (if rasterWriters.contains(area.name) then Seq("boundary-raster") else Seq.empty) ++
          (if geometryWriters.contains(area.name) then Seq("boundary-geometry") else Seq.empty) ++
          (if area.name == "library" then Seq("boundary-converter") else Seq.empty) ++
          (if yamlWriters.contains(area.name) then Seq("boundary-yaml") else Seq.empty),
        infraLibraries ++ area.infraLibraries,
        infraAllowed ++ area.infraLibraries,
        Seq(s"${area.modelRoot}.stored")
      )
      if area.name == "util.plugins" then implementation.copy(directory = s"$base/persistence") else implementation
    }
    val wire = Option.when(area.has(Wire)) {
      part(
        Wire,
        Seq(area.wireRoot),
        "wire-kernel" +: visible(area, Wire),
        wireLibraries,
        wireAllowed,
        Seq(area.wireRoot)
      )
    }
    val wireJs = wire.map(jvm => jvmToJs(jvm))
    val surface = Option.when(area.has(Surface)) {
      part(
        Surface,
        Seq(area.modelRoot),
        Seq(model.id) ++ wire.map(_.id) ++ Seq("operations", "boundary-markdown"),
        surfaceLibraries,
        modelAllowed ++ wireAllowed ++ surfaceLibraries
      )
    }
    val config = Option.when(area.has(Config)) {
      part(
        Config,
        Seq(area.configRoot),
        Seq(model.id, "boundary-config"),
        configLibraries,
        modelAllowed ++ configLibraries,
        Seq(area.configRoot)
      )
    }
    Seq(model) ++ verified ++ infra ++ wire ++ wireJs ++ surface ++ config
  }

  private def jvmToJs(jvm: Part): Part =
    jvm.copy(
      id = jsId(jvm.id),
      platform = Target.JS,
      directory = s"${jvm.directory}/js",
      sharedSources = Some(jvm.directory),
      dependsOn = jvm.dependsOn.map(jsId),
      captureChecked = CaptureChecking.onScalaJs
    )

  private def single(
      id: String,
      kind: PartKind,
      roots: Seq[String],
      deps: Seq[String],
      libraries: Seq[Library],
      allowed: Seq[Library],
      captureChecked: Boolean = true,
      rulesPlugin: Boolean = true,
      scopes: Seq[String] = Seq.empty,
      directory: Option[String] = None
  ): Part =
    Part(
      id,
      kind,
      id,
      roots,
      Target.JVM,
      directory.getOrElse(s"modules/$id"),
      None,
      deps,
      libraries,
      allowed,
      captureChecked,
      rulesPlugin,
      scopes
    )

  private def crossBuilt(
      jvm: Part,
      jsDependsOn: Option[Seq[String]] = None,
      jsLibraries: Seq[Library] = Seq.empty
  ): Seq[Part] = {
    val js = jvmToJs(jvm)
    Seq(
      jvm,
      js.copy(
        dependsOn = jsDependsOn.getOrElse(js.dependsOn),
        libraries = js.libraries ++ jsLibraries,
        allowed = js.allowed ++ jsLibraries
      )
    )
  }

  val chimneyIron: String = "chimney-iron"

  val nonEmptyDerivation: String = "nonempty-derivation"

  val wireSamples: String = "wire-samples"

  private def derivesCodecsOrSchemas(part: Part): Boolean =
    part.libraries.contains(L.jsonDerivation) || part.libraries.contains(L.schemaDerivation)

  private def onPlatform(id: String, platform: Target): String = platform match {
    case Target.JVM => id
    case Target.JS  => jsId(id)
  }

  def testEdges(part: Part): Seq[String] =
    if part.id == "architecture" then
      parts
        .filter(p =>
          p.platform == Target.JVM && p.rulesPlugin && p.id != "architecture" &&
            p.id != "enforcement-canaries"
        )
        .map(_.id)
    else if part.id == "plugin-testkit" then Seq("plugin-fixtures-testkit-probe")
    else if part.id == serverRoot then
      Seq(
        "cli",
        "console",
        "plugin-fixtures-media-trace",
        "plugin-fixtures-hello-ai",
        "util-http-fixtures",
        wireSamples
      )
    else if part.area == serverArea then
      Seq("plugin-fixtures-media-trace", "plugin-fixtures-hello-ai") ++
        serverPartTestEdges.getOrElse(part.id, Seq.empty)
    else if part.id == "util-http-infra" then Seq("util-http-fixtures")
    else if part.id == "web" then Seq(jsId(wireSamples))
    else if part.kind == PartKind.Surface && domainAreas.exists(_.name == part.area) then Seq(wireSamples)
    else if part.kind == PartKind.Plugin then Seq("plugin-testkit")
    else Seq.empty

  def providedEdges(part: Part): Seq[String] =
    (if part.libraries.contains(L.chimney) then Seq(chimneyIron) else Seq.empty) ++
      (if derivesCodecsOrSchemas(part) then Seq(onPlatform(nonEmptyDerivation, part.platform)) else Seq.empty)

  def runtimeEdges(part: Part): Seq[String] =
    if part.area == serverArea then plugins.filter(_.kind == Plugin).map(_.id)
    else if part.id == "cli" then Seq("plugins-calibre")
    else Seq.empty

  val kernel: Seq[Part] =
    crossBuilt(
      single(
        "newtype",
        Kernel,
        Seq("com.histmersion.kernel"),
        Seq.empty,
        Seq(L.iron, L.hearth),
        Seq(L.scala, L.iron, L.hearth)
      )
    ) ++
      crossBuilt(
        single("nonempty", Kernel, Seq("com.histmersion.util.nonempty"), Seq.empty, Seq.empty, Seq(L.scala))
      ) ++
      crossBuilt(
        single(
          nonEmptyDerivation,
          Kernel,
          Seq("com.histmersion.util.nonempty.derivation"),
          Seq("nonempty"),
          Seq(L.hearth),
          Seq(L.scala, L.hearth)
        )
      ) ++
      Seq(
        single(
          chimneyIron,
          Kernel,
          Seq("com.histmersion.kernel.chimney"),
          Seq("newtype"),
          Seq(L.chimneyForMacros, L.hearth),
          Seq(L.scala, L.iron, L.hearth, L.chimney)
        )
      ) ++
      Seq(
        single(
          Verification.libraryProjectId,
          ThirdParty,
          Seq.empty,
          Seq.empty,
          Seq.empty,
          Seq(L.scala),
          captureChecked = false,
          rulesPlugin = false
        ),
        single(
          "kernel-verified",
          Verified,
          Seq("com.histmersion.kernel.verified"),
          Seq(Verification.libraryProjectId),
          Seq.empty,
          Seq(L.scala)
        ),
        single(
          "domain-kernel",
          Kernel,
          Seq("com.histmersion.domain.kernel"),
          Seq("newtype", "nonempty", "kernel-verified"),
          Seq(L.iron, L.optics),
          Seq(L.scala, L.iron, L.optics)
        )
      ) ++
      crossBuilt(
        single(
          "wire-kernel",
          Kernel,
          Seq("com.histmersion.api.kernel"),
          Seq("newtype", "nonempty", "boundary-json", "boundary-text"),
          wireLibraries,
          wireAllowed,
          scopes = Seq("com.histmersion.api.kernel")
        )
      ) ++
      crossBuilt(
        single(
          "boundary-json",
          Boundary,
          Seq("com.histmersion.kernel.boundary.json"),
          Seq("newtype"),
          Seq(L.iron, L.jsoniter, L.jsonDerivation, L.tapirCore),
          Seq(L.scala, L.iron, L.jsoniter, L.jsonDerivation, L.jsonAst, L.tapirCore),
          scopes = Seq("com.histmersion.kernel.boundary.json")
        )
      ) ++
      crossBuilt(
        single(
          "boundary-text",
          Boundary,
          Seq("com.histmersion.kernel.boundary.text"),
          Seq("newtype"),
          Seq(L.iron),
          Seq(L.scala, L.iron)
        )
      ) ++
      Seq(
        single(
          "boundary-db",
          Boundary,
          Seq("com.histmersion.kernel.boundary.db"),
          Seq("newtype", "domain-kernel"),
          Seq(L.iron, L.magnum),
          Seq(L.scala, L.iron, L.optics, L.magnum)
        ),
        single(
          "boundary-config",
          Boundary,
          Seq("com.histmersion.kernel.boundary.config"),
          Seq("newtype", "domain-kernel"),
          Seq(L.iron, L.sconfig, L.configDerivation),
          Seq(L.scala, L.iron, L.optics, L.sconfig, L.configDerivation)
        ),
        single(
          "boundary-faults",
          Boundary,
          Seq("com.histmersion.kernel.boundary.faults"),
          Seq("newtype", "domain-kernel"),
          Seq.empty,
          Seq(L.scala, L.iron, L.optics)
        ),
        single(
          "boundary-raster",
          Format,
          Seq("com.histmersion.kernel.boundary.raster"),
          Seq("newtype", "domain-kernel"),
          Seq.empty,
          Seq(L.scala, L.iron, L.optics)
        ),
        single(
          "boundary-geometry",
          Format,
          Seq("com.histmersion.kernel.boundary.geometry"),
          Seq("newtype", "domain-kernel"),
          Seq.empty,
          Seq(L.scala, L.iron, L.optics)
        ),
        single(
          "boundary-http",
          Boundary,
          Seq("com.histmersion.kernel.boundary.http"),
          Seq("newtype"),
          Seq(L.iron, L.sttpClient),
          Seq(L.scala, L.iron, L.sttpClient)
        ),
        single(
          "boundary-process",
          Boundary,
          Seq("com.histmersion.kernel.boundary.process"),
          Seq("newtype"),
          Seq(L.iron),
          Seq(L.scala, L.iron)
        ),
        single(
          "boundary-cli",
          Boundary,
          Seq("com.histmersion.kernel.boundary.cli"),
          Seq("newtype"),
          Seq(L.iron, L.scallop),
          Seq(L.scala, L.iron, L.scallop)
        ),
        single(
          "boundary-markdown",
          Boundary,
          Seq("com.histmersion.kernel.boundary.markdown"),
          Seq("newtype", "wire-kernel"),
          Seq(L.flexmark),
          wireAllowed :+ L.flexmark
        ),
        single(
          "boundary-converter",
          Boundary,
          Seq("com.histmersion.kernel.boundary.converter"),
          Seq("newtype", "domain-kernel", "boundary-json", "util-http-infra"),
          Seq(L.iron, L.jsoniter, L.jsonDerivation, L.ironIntegration, L.jsonAst),
          Seq(L.scala, L.iron, L.optics, L.jsoniter, L.jsonDerivation, L.ironIntegration, L.jsonAst, L.sttpClient),
          scopes = Seq("com.histmersion.kernel.boundary.converter")
        ),
        single(
          "boundary-yaml",
          Boundary,
          Seq("com.histmersion.kernel.boundary.yaml"),
          Seq("newtype"),
          Seq(L.iron, L.snakeyaml),
          Seq(L.scala, L.iron, L.snakeyaml)
        ),
        jvmToJs(
          single(
            "boundary-dom",
            Boundary,
            Seq("com.histmersion.kernel.boundary.dom"),
            Seq("newtype"),
            Seq(L.iron, L.scalaJsDom),
            Seq(L.scala, L.iron, L.scalaJsDom)
          )
        ).copy(
          id = "boundary-dom",
          sharedSources = None,
          directory = "modules/boundary-dom",
          dependsOn = Seq("newtype-js")
        ),
        single(
          "operations",
          Runtime,
          Seq("com.histmersion.operations"),
          Seq("domain-kernel", "wire-kernel", "boundary-faults", "util-runtime-model"),
          Seq(L.tapirServer, L.chimp),
          Seq(L.scala, L.iron, L.optics) ++ wireAllowed ++ Seq(L.tapirServer, L.chimp)
        ),
        single("console", Runtime, Seq("com.histmersion.util.console"), Seq.empty, Seq.empty, Seq(L.scala)),
        single(
          "cli-kernel",
          Runtime,
          Seq("com.histmersion.cli.kernel"),
          Seq("wire-kernel", "console", "boundary-cli"),
          Seq(L.sttpClient),
          wireAllowed ++ Seq(L.sttpClient, L.scallop)
        ),
        jvmToJs(
          single(
            "web-kernel",
            Runtime,
            Seq("com.histmersion.web.kernel"),
            Seq("wire-kernel", "boundary-dom"),
            Seq(L.laminar),
            wireAllowed ++ Seq(L.laminar, L.scalaJsDom)
          )
        ).copy(
          id = "web-kernel",
          sharedSources = None,
          directory = "modules/web-kernel",
          dependsOn = Seq("wire-kernel-js", "boundary-dom")
        )
      )

  private val databaseFreeMechanisms: Seq[Part] = Seq(
    single(
      "util-http-transport",
      Infra,
      Seq("com.histmersion.util.http"),
      Seq("util-http-model", "util-storage-infra", "boundary-faults", "boundary-http"),
      infraLibraries.filterNot(_ == L.magnum) :+ L.sttpClient,
      infraAllowed.filterNot(library => Seq(L.magnum, L.postgres, L.hikari).contains(library)) :+ L.sttpClient,
      directory = Some("modules/util/http/transport")
    ).copy(area = "util.http"),
    single(
      "util-process-launcher",
      Infra,
      Seq("com.histmersion.util.process"),
      Seq("util-process-model", "util-storage-infra", "boundary-faults", "boundary-process"),
      infraLibraries.filterNot(_ == L.magnum),
      infraAllowed.filterNot(library => Seq(L.magnum, L.postgres, L.hikari).contains(library)),
      directory = Some("modules/util/process/launcher")
    ).copy(area = "util.process"),
    single(
      "util-plugins-host",
      Infra,
      Seq("com.histmersion.util.plugins"),
      Seq(
        "util-plugins-model",
        "util-http-transport",
        "util-process-launcher",
        "util-storage-infra",
        "boundary-faults"
      ),
      infraLibraries.filterNot(_ == L.magnum),
      infraAllowed.filterNot(library => Seq(L.magnum, L.postgres, L.hikari).contains(library)),
      directory = Some("modules/util/plugins/infra")
    ).copy(area = "util.plugins")
  )

  private val areaPartList: Seq[Part] = areas.flatMap(areaParts) ++ databaseFreeMechanisms

  private def partsOf(kind: PartKind, platform: Target): Seq[String] =
    areaPartList.filter(p => p.kind == kind && p.platform == platform).map(_.id)

  private val everyLibrary: Seq[Library] =
    Seq(
      L.scala,
      L.iron,
      L.ox,
      L.optics,
      L.parser,
      L.magnum,
      L.postgres,
      L.hikari,
      L.flyway,
      L.sttpClient,
      L.sconfig,
      L.configDerivation,
      L.chimney
    ) ++ wireLibraries ++ Seq(L.tapirServer, L.chimp, L.scribe, L.di, L.flexmark, L.snakeyaml)

  val serverArea: String = "server"

  val serverChain: Seq[(String, Seq[String])] = Seq(
    "server-util" -> utilAreas.map(_.name),
    "server-personal" -> Seq("personal"),
    "server-automation-runs" -> Seq("automation"),
    "server-automation-agents" -> Seq("automation"),
    "server-catalogue" -> Seq("catalogue"),
    "server-media" -> Seq("media"),
    "server-library" -> Seq("library"),
    "server-research" -> Seq("research"),
    "server-data" -> Seq.empty
  )

  val serverRoot: String = "server"

  val serverPartIds: Seq[String] = serverChain.map(_._1) :+ serverRoot

  val serverDatabaseFixtures: Seq[String] = Seq("util-database-infra", "library-infra")

  private def serverAreaParts(names: Seq[String]): Seq[String] = {
    val seen = names.flatMap(name => area(name).sees :+ name).toSet
    areaPartList
      .filter(p => seen.contains(p.area) && p.platform == Target.JVM && Seq(Surface, Infra, Config).contains(p.kind))
      .map(_.id)
  }

  private val serverLibraries: Seq[Library] = Seq(L.tapirServer, L.chimp, L.scribe, L.di, L.chimney)

  val serverParts: Seq[Part] = serverChain.zipWithIndex.map { case ((id, areaNames), index) =>
    val below = if index == 0 then Seq.empty else Seq(serverChain(index - 1)._1)
    single(
      id,
      Client,
      Seq("com.histmersion.server"),
      below ++ serverAreaParts(areaNames) ++ Seq("operations"),
      serverLibraries,
      everyLibrary,
      directory = Some(s"modules/server/${id.stripPrefix("server-")}")
    ).copy(area = serverArea)
  }

  val serverPartTestEdges: Map[String, Seq[String]] = Map(
    "server-automation-runs" -> Seq("cli"),
    "server-catalogue" -> Seq("console")
  )

  def testSupport(part: Part): Seq[String] =
    if part.area != serverArea then Seq.empty
    else serverPartIds.takeWhile(_ != part.id) ++ serverDatabaseFixtures

  val clients: Seq[Part] = Seq(
    single(
      serverRoot,
      Client,
      Seq("com.histmersion.server"),
      partsOf(Surface, Target.JVM) ++ partsOf(Infra, Target.JVM) ++ partsOf(Config, Target.JVM) ++
        Seq("operations", serverChain.last._1),
      Seq(L.tapirServer, L.chimp, L.scribe, L.di, L.chimney, L.openApiForTests),
      everyLibrary :+ L.openApiForTests
    ),
    single(
      "cli",
      Client,
      Seq("com.histmersion.cli"),
      partsOf(Wire, Target.JVM) ++
        Seq(
          "cli-kernel",
          "console",
          "boundary-cli",
          "boundary-yaml",
          "util-storage-infra",
          "util-settings-config",
          "util-plugins-host",
          "util-plugins-config"
        ),
      Seq(L.scallop, L.sttpClient),
      wireAllowed ++ Seq(L.scallop, L.sttpClient, L.snakeyaml)
    ),
    jvmToJs(
      single(
        "web",
        Client,
        Seq("com.histmersion.web"),
        Seq.empty,
        Seq(L.laminar, L.optics),
        wireAllowed ++ Seq(L.laminar, L.scalaJsDom)
      )
    ).copy(
      id = "web",
      sharedSources = None,
      directory = "modules/web",
      dependsOn = partsOf(Wire, Target.JS) ++ Seq("web-kernel", "boundary-dom")
    )
  )

  val databaseFree: Seq[String] = Seq("cli")

  val upstreamServices: Seq[String] =
    Seq(
      "openalex",
      "crossref",
      "archiveorg",
      "core",
      "pmc",
      "europepmc",
      "wikidata",
      "jats",
      "landing",
      "dating",
      "media",
      "unpaywall"
    )

  val pluginKinds: Map[String, Seq[String]] = Map(
    "fetchers" -> Seq("openalex", "crossref", "archiveorg", "core", "pmc", "europepmc", "landing", "jats", "unpaywall"),
    "events" -> Seq("wikidata", "dating"),
    "media" -> Seq("media", "wikidata", "dating"),
    "gazetteers" -> Seq("wikidata"),
    "ai-http" -> Seq.empty,
    "ai-cli" -> Seq.empty,
    "calibre" -> Seq.empty,
    "translators" -> Seq.empty,
    "vaults" -> Seq.empty
  )

  private val pluginAllowed = Seq(L.scala, L.iron)

  private val upstreamJson = Seq(L.jsoniter, L.jsonAst)

  private val upstreamJsonKinds: Set[String] = Set("fetchers", "events", "media", "gazetteers", "calibre")

  private def pluginLibraries(kind: String): Seq[Library] =
    (if upstreamJsonKinds.contains(kind) then L.sttpClient +: upstreamJson else Seq(L.sttpClient)) ++
      (if kind == "media" then Seq(L.chimney) else Seq.empty)

  private def upstreamLibraries(service: String): Seq[Library] =
    (L.sttpClient +: upstreamJson) ++ (if service == "media" then Seq(L.parser) else Seq.empty)

  val plugins: Seq[Part] =
    Seq(
      single(
        "plugin-api",
        PluginApi,
        Seq("com.histmersion.plugin.api"),
        Seq("newtype"),
        Seq(L.iron) ++ upstreamJson,
        pluginAllowed ++ upstreamJson,
        captureChecked = true
      )
    ) ++ upstreamServices.map { service =>
      single(
        s"upstreams-$service",
        Upstream,
        Seq(s"com.histmersion.upstreams.$service"),
        Seq("plugin-api"),
        upstreamLibraries(service),
        pluginAllowed ++ upstreamLibraries(service),
        captureChecked = true,
        directory = Some(s"modules/upstreams/$service")
      )
    } ++ pluginKinds.toSeq.sortBy(_._1).map { case (kind, upstreams) =>
      single(
        s"plugins-$kind",
        Plugin,
        Seq(s"com.histmersion.plugins.${kind.replace("-", "")}"),
        "plugin-api" +: upstreams.map(u => s"upstreams-$u"),
        pluginLibraries(kind),
        pluginAllowed ++ pluginLibraries(kind),
        captureChecked = true,
        directory = Some(s"modules/plugins/$kind")
      )
    } ++ Seq(
      single(
        "plugin-testkit",
        PluginTestkit,
        Seq("com.histmersion.plugin.testkit"),
        Seq("plugin-api", "util-plugins-infra", "util-plugins-config"),
        Seq(L.jsonDerivation),
        infraAllowed ++ configLibraries ++ Seq(L.sttpClient),
        captureChecked = false,
        scopes = Seq("com.histmersion.plugin.testkit.recorded")
      ),
      single(
        "plugin-resolver",
        PluginResolver,
        Seq("com.histmersion.pluginresolver"),
        Seq("console", "util-storage-infra"),
        Seq(L.coursierInterface),
        Seq(L.scala, L.coursierInterface),
        captureChecked = false
      )
    ) ++ Seq("hello", "hello-ai", "hello-lib", "hello-deps", "testkit-probe", "media-trace").map { fixture =>
      single(
        s"plugin-fixtures-$fixture",
        PluginFixture,
        Seq(s"com.histmersion.fixtures.${fixture.replace("-", "")}"),
        Seq("plugin-api"),
        Seq.empty,
        pluginAllowed,
        captureChecked = false,
        directory = Some(s"modules/plugin-fixtures/$fixture")
      )
    }

  val tools: Seq[Part] = Seq(
    single(
      "enforcement-rules",
      CompilerPlugin,
      Seq("com.histmersion.enforcement.rules"),
      Seq.empty,
      Seq(L.compiler),
      Seq(L.scala, L.compiler),
      captureChecked = false,
      rulesPlugin = false
    ),
    single(
      "enforcement-canaries",
      Tool,
      Seq("com.histmersion.enforcement.canaries"),
      Seq(
        "enforcement-rules",
        "newtype",
        "domain-kernel",
        "util-process-infra",
        "util-runtime-model",
        "util-database-infra"
      ),
      Seq(L.compilerForTests),
      Seq(L.scala, L.compiler),
      captureChecked = false
    ),
    single(
      "architecture",
      Tool,
      Seq("com.histmersion.architecture"),
      Seq.empty,
      Seq(L.arch4sForTests),
      Seq(L.scala, L.arch4sForTests),
      captureChecked = false
    )
  )

  val testFixtures: Seq[Part] = Seq(
    single(
      "util-http-fixtures",
      Infra,
      Seq("com.histmersion.util.http.fixtures"),
      Seq("util-http-model"),
      Seq.empty,
      modelAllowed,
      directory = Some("modules/util/http/fixtures")
    ).copy(area = "util.http")
  ) ++ crossBuilt(
    single(
      wireSamples,
      Wire,
      Seq("com.histmersion.api.samples"),
      "wire-kernel" +: partsOf(Wire, Target.JVM),
      Seq(L.iron, L.jsoniter, L.optics),
      wireAllowed
    )
  )

  val parts: Seq[Part] = kernel ++ areaPartList ++ testFixtures ++ serverParts ++ clients ++ plugins ++ tools

  def part(id: String): Part = parts.find(_.id == id).get
}
