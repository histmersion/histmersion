package com.histmersion
package util.data.cluster

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{Multiple, Positive}

import java.util.Locale

import scala.math.{max, min}
import scala.util.Try

final case class Tuning(
    sharedBuffers: Tuning.Size,
    effectiveCacheSize: Tuning.Size,
    workMem: Tuning.Size,
    maintenanceWorkMem: Tuning.Size,
    maxConnections: Tuning.Connections
) derives CanEqual:
  def size(parameter: Tuning.Parameter): Tuning.Size = parameter match
    case Tuning.Parameter.SharedBuffers      => sharedBuffers
    case Tuning.Parameter.EffectiveCacheSize => effectiveCacheSize
    case Tuning.Parameter.WorkMem            => workMem
    case Tuning.Parameter.MaintenanceWorkMem => maintenanceWorkMem

  def settings(memory: Option[Tuning.Memory]): Vector[Tuning.Setting] =
    Tuning.Parameter.values.toVector.flatMap(parameter =>
      size(parameter).on(parameter, memory).map(bytes => Tuning.Setting(parameter.setting, bytes.written))
    ) :+ Tuning.Setting(Tuning.Setting.Name.of("max_connections"), Tuning.Connections.written(maxConnections))

object Tuning:
  enum Parameter derives CanEqual:
    case SharedBuffers, EffectiveCacheSize, WorkMem, MaintenanceWorkMem

    def setting: Setting.Name =
      Setting.Name.of(productPrefix.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT))

    def key: Key = Key.of(productPrefix.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT))

    def auto(memory: Memory): Bytes = this match
      case SharedBuffers =>
        Bytes.share(memory, divisor = 16, least = Bytes.megabytes(128), most = Some(Bytes.gigabytes(2)))
      case EffectiveCacheSize => Bytes.share(memory, divisor = 2, least = Bytes.megabytes(512), most = None)
      case WorkMem            => Bytes.megabytes(16)
      case MaintenanceWorkMem =>
        Bytes.share(memory, divisor = 32, least = Bytes.megabytes(64), most = Some(Bytes.gigabytes(1)))

  enum Size derives CanEqual:
    case Auto
    case Unset
    case Exactly(bytes: Bytes)

    def on(parameter: Parameter, memory: Option[Memory]): Option[Bytes] = this match
      case Auto           => memory.map(parameter.auto)
      case Unset          => None
      case Exactly(bytes) => Some(bytes)

  object Size:
    def from(written: Written): Option[Size] =
      val text = Written.text(written).trim
      if text.isEmpty then Some(Unset)
      else if text.equalsIgnoreCase("auto") then Some(Auto)
      else
        val digits = text.takeWhile(_.isDigit)
        val unit = text.drop(digits.length).trim
        for
          count <- digits.toLongOption
          scale <- Scale.values.find(_.unit == unit)
          bytes <- Bytes.of(count, scale)
        yield Exactly(bytes)

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[cluster] def of(text: String): Key = carry(text)

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    private[cluster] def text(written: Written): String = unwrap(written)

  enum Scale derives CanEqual:
    case Terabytes, Gigabytes, Megabytes, Kilobytes

    private[cluster] def unit: String = this match
      case Terabytes => "TB"
      case Gigabytes => "GB"
      case Megabytes => "MB"
      case Kilobytes => "kB"

    private[cluster] def bytes: Long = this match
      case Terabytes => 1L << 40
      case Gigabytes => 1L << 30
      case Megabytes => 1L << 20
      case Kilobytes => 1L << 10

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Positive & Multiple[1024L]]:
    private[cluster] def of(count: Long, scale: Scale): Option[Bytes] =
      Try(Math.multiplyExact(count, scale.bytes)).toOption.flatMap(bytes => refine(bytes).toOption)

    private[cluster] def megabytes(count: Int): Bytes = scaled(count.toLong, Scale.Megabytes)

    private[cluster] def gigabytes(count: Int): Bytes = scaled(count.toLong, Scale.Gigabytes)

    private[cluster] def share(memory: Memory, divisor: Int, least: Bytes, most: Option[Bytes]): Bytes =
      val whole = max(1L, Memory.bytes(memory) / Scale.Megabytes.bytes / divisor) * Scale.Megabytes.bytes
      val bounded = most.fold(whole)(limit => min(unwrap(limit), whole))
      scaled(max(unwrap(least), bounded) / Scale.Kilobytes.bytes, Scale.Kilobytes)

    private def scaled(count: Long, scale: Scale): Bytes =
      of(max(1L, count), scale).getOrElse(throw IllegalStateException(s"no size of $count ${scale.unit}"))

    extension (bytes: Bytes)
      def written: Setting.Value =
        val scale = Scale.values.find(scale => unwrap(bytes) % scale.bytes == 0).getOrElse(Scale.Kilobytes)
        Setting.Value.of(s"${(unwrap(bytes) / scale.bytes).toString}${scale.unit}")

  type Memory = Memory.T
  object Memory extends Newtype[Long, Positive]:
    def counted(text: Cluster.Text): Option[Memory] =
      Cluster.Text.said(text).trim.toLongOption.flatMap(bytes => refine(bytes).toOption)

    def listed(meminfo: Cluster.Text): Option[Memory] =
      Cluster.Text
        .said(meminfo)
        .linesIterator
        .find(_.startsWith("MemTotal:"))
        .map(_.stripPrefix("MemTotal:").trim)
        .filter(_.endsWith("kB"))
        .flatMap(_.takeWhile(_.isDigit).toLongOption)
        .flatMap(kilobytes => Try(Math.multiplyExact(kilobytes, Scale.Kilobytes.bytes)).toOption)
        .flatMap(bytes => refine(bytes).toOption)

    private[cluster] def bytes(memory: Memory): Long = unwrap(memory)

  type Connections = Connections.T
  object Connections extends Newtype[Int, Positive]:
    private[cluster] def written(connections: Connections): Setting.Value =
      Setting.Value.of(unwrap(connections).toString)

  final case class Setting(name: Setting.Name, value: Setting.Value) derives CanEqual

  object Setting:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[cluster] def of(text: String): Name = carry(text)
      private[cluster] def text(name: Name): String = unwrap(name)

    type Value = Value.T
    object Value extends Newtype[String, Pure]:
      private[cluster] def of(text: String): Value = carry(text)
      private[cluster] def text(value: Value): String = unwrap(value)
