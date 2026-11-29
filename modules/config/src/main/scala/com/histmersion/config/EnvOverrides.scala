package com.histmersion
package config

import org.ekrich.config.{
  Config,
  ConfigFactory,
  ConfigResolveOptions,
  ConfigResolver,
  ConfigValue,
  ConfigValueFactory,
  ConfigValueType
}
import com.histmersion.config.edit.SettingKind.valueTypeEquality

import scala.jdk.CollectionConverters.*
import scala.util.Try
import com.histmersion.lint.{atBoundary, movesTo, BoundaryKind, FeaturePlace}

@atBoundary(BoundaryKind.Config, "applies HISTMERSION_* environment variables as HOCON overrides")
@movesTo(FeaturePlace.Config)
object EnvOverrides:
  private val Marker = "\u0001histmersion-env\u0001"

  final private class EveryVariable extends ConfigResolver:
    def lookup(path: String): ConfigValue = ConfigValueFactory.fromAnyRef(Marker + path)
    def withFallback(fallback: ConfigResolver): ConfigResolver = this

  def layer(defaults: Config, env: Config): Config =
    val listed = lists(defaults)
    variables(defaults).foldLeft(ConfigFactory.empty) { case (acc, (key, variable)) =>
      Option(env.root.get(variable)) match
        case Some(value) => acc.withValue(key, if listed.contains(key) then elements(value) else value)
        case None        => acc
    }

  def textAsLists(defaults: Config, settings: Config): Config =
    lists(defaults).foldLeft(settings) { (acc, key) =>
      Try(acc.getValue(key)).toOption match
        case Some(text) if text.valueType == ConfigValueType.STRING => acc.withValue(key, elements(text))
        case _                                                      => acc
    }

  private def variables(defaults: Config): List[(String, String)] =
    Try(defaults.resolve(ConfigResolveOptions.noSystem.appendResolver(EveryVariable()))).toOption.toList
      .flatMap(_.entrySet.asScala.toList)
      .flatMap(e =>
        e.getValue.unwrapped match
          case s: String if s.startsWith(Marker) => List(e.getKey -> s.drop(Marker.length))
          case _                                 => Nil
      )

  private def lists(defaults: Config): Set[String] =
    Try(defaults.resolve(ConfigResolveOptions.noSystem)).toOption.toList
      .flatMap(plain =>
        variables(defaults)
          .map(_._1)
          .filter(key => Try(plain.getValue(key).valueType == ConfigValueType.LIST).getOrElse(false))
      )
      .toSet

  private def elements(value: ConfigValue): ConfigValue =
    value.unwrapped match
      case text: String =>
        ConfigValueFactory.fromIterable(
          text.split(',').toList.map(_.trim).filter(_.nonEmpty).asJava,
          value.origin.description
        )
      case _ => value
