package com.histmersion
package util.plugins

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

final case class LinkedPlugins(
    digest: LinkedPlugins.Digest,
    spiVersion: LinkedPlugins.SpiVersion,
    mode: LinkedPlugins.Mode,
    jars: Vector[LinkedPlugins.Jar],
    dependencies: Vector[LinkedPlugins.Dependency],
    kit: Option[LinkedPlugins.Kit],
    linkedAt: Option[LinkedPlugins.LinkedAt]
)

object LinkedPlugins:
  def of(recorded: Recorded): LinkedPlugins =
    val jars = recorded.jars.map(jar => Jar(jar.file, jar.sha256, jar.plugins.distinct.sorted)).sortBy(_.file)
    LinkedPlugins(
      Digest.of(jars),
      recorded.spiVersion,
      recorded.mode,
      jars,
      recorded.dependencies.sortBy(_.file),
      recorded.kit,
      recorded.linkedAt
    )

  final case class Recorded(
      spiVersion: SpiVersion,
      mode: Mode,
      jars: Vector[Jar],
      dependencies: Vector[Dependency],
      kit: Option[Kit],
      linkedAt: Option[LinkedAt]
  )

  final case class Jar(file: File, sha256: Sha256, plugins: Vector[Id]):
    private[plugins] def line: String = s"${File.text(file)} ${Sha256.text(sha256)}\n"

  final case class Dependency(file: File, sha256: Sha256)

  enum Mode derives CanEqual:
    case Native, Jvm

  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]:
    def of(jars: Vector[Jar]): Digest =
      val listed = jars.sortBy(_.file).map(_.line).mkString
      carry(MessageDigest.getInstance("SHA-256").digest(listed.getBytes(UTF_8)).map(byte => f"$byte%02x").mkString)

  type SpiVersion = SpiVersion.T
  object SpiVersion extends Newtype[Int, Pure]

  type File = File.T
  object File extends Newtype[String, Pure]:
    private[plugins] def text(file: File): String = unwrap(file)

  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]:
    private[plugins] def text(sha256: Sha256): String = unwrap(sha256)

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Kit = Kit.T
  object Kit extends Newtype[String, Pure]

  type LinkedAt = LinkedAt.T
  object LinkedAt extends Newtype[String, Pure]
