package com.histmersion
package config.edit

import com.histmersion.util.problem.Problem
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match
import org.ekrich.config.ConfigUtil

import scala.jdk.CollectionConverters.*
import scala.util.Try
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
type SettingKeyRule = Match["histmersion(\\.[A-Za-z0-9_][A-Za-z0-9_-]*)+"]

type SettingKey = SettingKey.T

object SettingKey extends Newtype[String, SettingKeyRule]:
  type HoconPath = HoconPath.T
  object HoconPath extends Newtype[String, Pure]
  type Relative = Relative.T
  object Relative extends Newtype[String, Pure]
  type Segment = Segment.T
  object Segment extends Newtype[String, Pure]

  type ParseRaw = ParseRaw.T
  object ParseRaw extends Newtype[String, Pure]

  val Root = "histmersion"

  def parse(raw: ParseRaw): Either[Problem, SettingKey] =
    val t = Option(raw).map(_.value).getOrElse("").trim
    val full = if t == Root || t.startsWith(s"$Root.") then t else s"$Root.$t"
    either(full).left.map(_ => Problem.Invalid.malformed(refused(t)))

  extension (k: SettingKey)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def segments: List[Segment] = k.value.split('.').toList.map(Segment(_))

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def relative: Relative = Relative(k.value.stripPrefix(s"$Root."))

    def leaf: Segment = segments.last

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def hoconPath: HoconPath = HoconPath(ConfigUtil.joinPath(segments.map(_.value).asJava))

    def within(other: SettingKey): Boolean = k == other || k.value.startsWith(other.value + ".")

    def personHeld: Boolean = SettingPolicy.PersonHeld.exists(k.within)
    def parent: Option[SettingKey] =
      Option.when(segments.size > 2)(SettingKey.applyUnsafe(segments.init.mkString(".")))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromHocon(path: HoconPath): Option[SettingKey] =
    Try(ConfigUtil.splitPath(path.value).asScala.toList).toOption.flatMap(ws => either(ws.mkString(".")).toOption)
