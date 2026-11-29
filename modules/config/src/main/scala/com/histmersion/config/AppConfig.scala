package com.histmersion
package config

import com.histmersion.util.problem.{Problem, Problems, Raised}
import com.histmersion.util.mcp.McpConfig
import com.histmersion.util.log.LogConfig
import org.ekrich.config.{ConfigFactory, ConfigResolveOptions}
import hearth.kindlings.sconfigderivation.ConfigReader
import hearth.kindlings.sconfigderivation.annotations.configKey
import com.histmersion.lint.{atBoundary, movesTo, BoundaryKind, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Config, "reads the HOCON layers into the typed application config")
@movesTo(FeaturePlace.Config)
final case class AppConfig(
    server: ServerConfig,
    db: DbConfig,
    converter: ConverterConfig,
    corpus: CorpusConfig,
    backups: BackupsConfig,
    maintenance: MaintenanceConfig,
    log: LogConfig,
    bundles: BundlesConfig,
    storage: StorageConfig,
    merge: MergeConfig,
    limits: Limits,
    ui: UiSettings,
    cli: CliConfig,
    query: QueryConfig,
    lint: LintConfig,
    places: PlacesConfig,
    periods: PeriodsConfig,
    init: InitConfig,
    acquire: AcquireConfig,
    auth: AuthConfig,
    runtime: RuntimeConfig,
    agents: AgentsConfig,
    @configKey("agents") libraryAgents: LibraryAgentsConfig,
    @configKey("agents") researchAgents: ResearchAgentsConfig,
    media: MediaConfig,
    events: EventsConfig,
    config: ConfigReload.Config,
    basemap: BasemapConfig,
    mcp: McpConfig,
    setup: SetupConfig = SetupConfig(completed = SetupConfig.Completed(false))
) derives ConfigReader

object AppConfig:
  /** reference.conf with the environment's overrides — no user file. What tests and `about`-less tools read. Must run
    * on a platform thread (main), not an Ox virtual thread: the env read uses GraalVM StackValue under native-image.
    */

  def load(): AppConfig = load(ConfigFactory.systemEnvironment())

  def load(env: org.ekrich.config.Config): AppConfig =
    decode(ConfigLayers.merged(ConfigLayers.reference, ConfigFactory.empty, env)) match
      case Right(cfg) => cfg
      case Left(err)  => throw Raised(err)

  def loadWithUserFile(): Either[Problems, LoadedConfig] =
    val env = ConfigFactory.systemEnvironment()
    loadWithUserFile(env, UserPaths.configFile(Environment.of(env).lookup))

  def loadWithUserFile(
      env: org.ekrich.config.Config,
      file: Option[java.nio.file.Path]
  ): Either[Problems, LoadedConfig] =
    // Parse reference.conf and resolve ${?ENV} overrides from the given environment only — deliberately
    // NOT ConfigFactory.load(), which folds ALL system properties into HOCON (dotted keys like
    // `io.netty.allocator.type` then collide and blow up sconfig under native-image).
    val reference = ConfigLayers.reference
    file match
      case None =>
        val merged = ConfigLayers.merged(reference, ConfigFactory.empty, env)
        decode(merged)
          .map(
            LoadedConfig(
              _,
              UserConfigFile(None, loaded = UserConfigFile.Loaded(false)),
              env = env,
              merged = ConfigReload.settings(merged)
            )
          )
      case Some(p) =>
        ConfigLayers.parse(p).flatMap {
          case None =>
            val merged = ConfigLayers.merged(reference, ConfigFactory.empty, env)
            decode(merged)
              .map(
                LoadedConfig(
                  _,
                  UserConfigFile(Some(p), loaded = UserConfigFile.Loaded(false)),
                  env = env,
                  merged = ConfigReload.settings(merged)
                )
              )
          case Some(user) => withUser(reference, user, env, Some(p))
        }

  def parseUserFile(file: java.nio.file.Path): Either[Problem, Option[org.ekrich.config.Config]] =
    ConfigLayers.parse(file)

  def writtenIn(file: java.nio.file.Path)(origin: org.ekrich.config.ConfigOrigin): Boolean =
    ConfigLayers.sameFile(origin, file)

  def loadWithUserText(env: org.ekrich.config.Config, text: String): Either[Problems, LoadedConfig] =
    try withUser(ConfigLayers.reference, ConfigFactory.parseString(text), env, None)
    catch case e: org.ekrich.config.ConfigException => Left(ConfigLayers.unreadable(e, MergedSettings))

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private def withUser(
      reference: org.ekrich.config.Config,
      user: org.ekrich.config.Config,
      env: org.ekrich.config.Config,
      p: Option[java.nio.file.Path]
  ): Either[Problems, LoadedConfig] =
    for
      known <- resolved(reference.resolve(ConfigResolveOptions.noSystem))
      keys <- ConfigLayers.check(user, known)
      // the file's OWN values are checked, not what the environment leaves of them: a mistyped
      // setting that an env var happens to shadow today is still a broken file
      asFiled <- resolved(EnvOverrides.textAsLists(reference, user.withFallback(reference).withFallback(env).resolve()))
      _ <- ConfigLayers.typeCheck(keys.settings, asFiled, known)
      merged <- resolved(ConfigLayers.merged(reference, user, env))
      cfg <- decode(merged)
    yield LoadedConfig(
      cfg,
      UserConfigFile(
        p,
        loaded = UserConfigFile.Loaded(true),
        keys.unknown.map(u => UserConfigFile.UnknownKeys(u.value))
      ),
      user,
      env,
      ConfigReload.settings(merged)
    )

  def lookup(env: org.ekrich.config.Config): String => Option[String] =
    name =>
      Option(env.root.get(name)).map(_.unwrapped).collect { case s: String => s; case o if o != null => o.toString }

  private val MergedSettings = Problem.Where("the settings")

  private def resolved(c: => org.ekrich.config.Config): Either[Problems, org.ekrich.config.Config] =
    try Right(c.resolve())
    catch case e: org.ekrich.config.ConfigException => Left(ConfigLayers.unreadable(e, MergedSettings))

  def fromMerged(c: org.ekrich.config.Config): Either[Problems, AppConfig] = decode(c)

  private def decode(c: => org.ekrich.config.Config): Either[Problems, AppConfig] =
    try ConfigReader[AppConfig].from(c.getConfig("histmersion").root).left.map(ConfigLayers.describe)
    catch case e: org.ekrich.config.ConfigException => Left(ConfigLayers.unreadable(e, MergedSettings))
