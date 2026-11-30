package com.histmersion
package config

import scala.annotation.tailrec
import org.ekrich.config.Config

import java.nio.file.Path
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Config)
final case class UserPaths(environment: Environment, osName: UserPaths.OsName):
  def isMac: Boolean = UserPaths.isMac(osName)
  def defaultDataDir: Option[Path] = UserPaths.defaultDataDir(environment.lookup, osName)
  def dataDir(configured: RuntimeConfig.DataDir): Option[Path] =
    UserPaths.dataDir(configured, environment.lookup, osName)
  def cacheDir: Option[Path] = UserPaths.cacheDir(environment.lookup)
  def configFile: Option[Path] = UserPaths.configFile(environment.lookup)

@tolerated(LintRule.CanEqualHome, "pending G67 (a foreign type's CanEqual in one file; its users share no module yet)")
object UserPaths:

  given pathEquality: CanEqual[java.nio.file.Path, java.nio.file.Path] = CanEqual.derived

  type BasemapDir = BasemapDir.T
  object BasemapDir extends Newtype[String, Pure]
  type Lookup = Environment.VariablesKey => Option[Environment.VariablesValue]
  type HomeDir = HomeDir.T
  object HomeDir extends Newtype[String, Pure]

  type OsName = OsName.T
  object OsName extends Newtype[String, Pure]

  val ConfigEnv: Environment.VariablesKey = Environment.VariablesKey("HISTMERSION_CONFIG")

  val ConfigFileName = "histmersion.conf"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isMac(osName: OsName): Boolean = osName.value.toLowerCase(java.util.Locale.ROOT).contains("mac")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def home(env: Lookup): Option[HomeDir] =
    env(Environment.VariablesKey("HOME")).map(_.value.trim).filter(_.nonEmpty).map(HomeDir(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def defaultDataDir(env: Lookup, osName: OsName): Option[Path] =
    if isMac(osName) then home(env).map(h => Path.of(h.value, "Library", "Application Support", "Histmersion"))
    else
      env(Environment.VariablesKey("XDG_DATA_HOME"))
        .map(_.value.trim)
        .filter(_.nonEmpty)
        .map(Path.of(_, "histmersion"))
        .orElse(home(env).map(h => Path.of(h.value, ".local", "share", "histmersion")))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def dataDir(configured: RuntimeConfig.DataDir, env: Lookup, osName: OsName): Option[Path] =
    Option(configured).map(_.value.trim).filter(_.nonEmpty).map(Path.of(_)).orElse(defaultDataDir(env, osName))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def cacheDir(env: Lookup): Option[Path] =
    env(Environment.VariablesKey("XDG_CACHE_HOME"))
      .map(_.value.trim)
      .filter(_.nonEmpty)
      .map(Path.of(_))
      .orElse(home(env).map(h => Path.of(h.value, ".cache")))
      .map(_.resolve("histmersion").toAbsolutePath.normalize)

  @tolerated(LintRule.Global, "pending G15 (no globals; everything from config)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def basemapDir(configured: BasemapDir, initDataDir: RuntimeConfig.DataDir, env: Lookup): Path =
    Option(configured)
      .map(_.value.trim)
      .filter(_.nonEmpty)
      .map(p => Path.of(p.replaceFirst("^~", System.getProperty("user.home"))))
      .orElse(cacheDir(env).map(_.resolve("basemap")))
      .getOrElse(Path.of(initDataDir.value).resolve("basemap"))
      .toAbsolutePath
      .normalize

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def configFile(env: Lookup): Option[Path] =
    val explicit = env(ConfigEnv)
      .map(_.value.trim)
      .filter(_.nonEmpty)
      .map(p => Path.of(home(env).filter(_ => p == "~" || p.startsWith("~/")).fold(p)(h => h.value + p.drop(1))))
    explicit
      .orElse {
        env(Environment.VariablesKey("XDG_CONFIG_HOME"))
          .map(_.value.trim)
          .filter(_.nonEmpty)
          .map(Path.of(_))
          .orElse(home(env).map(h => Path.of(h.value, ".config")))
          .map(_.resolve("histmersion").resolve(ConfigFileName))
      }
      .map(_.toAbsolutePath.normalize)
