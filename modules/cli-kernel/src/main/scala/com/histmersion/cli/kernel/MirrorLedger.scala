package com.histmersion
package cli.kernel

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

final case class MirrorLedger(exported: Map[String, String]):
  def fate(relative: String, existing: Option[String], rendered: String): MirrorLedger.Fate =
    existing match
      case None => MirrorLedger.Fate.Replace
      case Some(text) if text == rendered || exported.get(relative).contains(MirrorLedger.digest(text)) =>
        MirrorLedger.Fate.Replace
      case Some(_) => MirrorLedger.Fate.Keep

  def removal(relative: String, existing: Option[String]): MirrorLedger.Fate =
    existing match
      case None                                                                     => MirrorLedger.Fate.Replace
      case Some(text) if exported.get(relative).contains(MirrorLedger.digest(text)) => MirrorLedger.Fate.Replace
      case Some(_)                                                                  => MirrorLedger.Fate.Keep

  def recorded(relative: String, text: String): MirrorLedger =
    MirrorLedger(exported.updated(relative, MirrorLedger.digest(text)))

  def forgotten(relative: String): MirrorLedger = MirrorLedger(exported - relative)

  def written: String =
    exported.toVector.sortBy(_._1).map((relative, hash) => s"$hash\t$relative\n").mkString

object MirrorLedger:
  val file: String = ".histmersion-mirror.tsv"

  enum Fate derives CanEqual:
    case Replace, Keep

  def empty: MirrorLedger = MirrorLedger(Map.empty)

  def parsed(text: String): MirrorLedger =
    MirrorLedger(
      text.linesIterator
        .flatMap(line =>
          line.split('\t').toVector match
            case Vector(hash, relative) if hash.length == 64 && relative.nonEmpty => Some(relative -> hash)
            case _                                                                => None
        )
        .toMap
    )

  def digest(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)).map(byte => f"${byte & 0xff}%02x").mkString
