package com.histmersion
package util.storage
import com.histmersion.util.problem.Problem

import java.io.InputStream
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait ContentStore:
  def find(sha256: Sha256): Option[(ByteSource, ContentStore.Ext)]

  def store(sha256: Sha256, ext: ContentStore.Ext, in: InputStream): Either[Problem, Unit]

object ContentStore:
  type Digest = Digest.T
  object Digest extends Newtype[Array[Byte], Pure]
  type Ext = Ext.T
  object Ext extends Newtype[String, Pure]

  val none: ContentStore = new ContentStore:
    def find(sha256: Sha256): Option[(ByteSource, Ext)] = None
    def store(sha256: Sha256, ext: Ext, in: InputStream): Either[Problem, Unit] =
      Left(Problem.Config.Unavailable(Problem.Config.Capability.Originals))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def safeExt(ext: Ext): Ext =
    val e = ext.value.trim.toLowerCase(java.util.Locale.ROOT)
    if e.nonEmpty && e.length <= 8 && e.forall(_.isLetterOrDigit) then Ext(e) else Ext("bin")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def hex(digest: Digest): Sha256 = Sha256.applyUnsafe(java.util.HexFormat.of().formatHex(digest.value))
