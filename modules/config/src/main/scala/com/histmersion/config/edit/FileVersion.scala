package com.histmersion
package config.edit

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
type FileVersionRule = Match["none|[0-9a-f]{64}"]

type FileVersion = FileVersion.T

object FileVersion extends Newtype[String, FileVersionRule]:

  val Missing: FileVersion = applyUnsafe("none")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(text: Option[ConfigFileState.Text]): FileVersion = text.fold(Missing) { t =>
    val d = MessageDigest.getInstance("SHA-256").digest(t.value.getBytes(StandardCharsets.UTF_8))
    applyUnsafe(d.map(b => f"${b & 0xff}%02x").mkString)
  }
