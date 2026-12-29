package com.histmersion
package web.explore

import api.library.findings.Finding
import web.kernel.map.JsValue

import scala.math.round

enum Certainty derives CanEqual:
  case Stated(level: Finding.Confidence)
  case Unstated

  def rank: Int = this match
    case Stated(level) => 2 * Certainty.levelRank(level)
    case Unstated      => 2 * Certainty.levelRank(Finding.Confidence.High) - 1

  def tinted(stop: PeriodRamp.Stop): PeriodRamp.Stop =
    val grey = round(0.299 * stop.red + 0.587 * stop.green + 0.114 * stop.blue).toInt
    this match
      case Unstated      => PeriodRamp.Stop(red = grey, green = grey, blue = grey)
      case Stated(level) =>
        val saturation = Certainty.saturation(level)
        if saturation >= 1.0 then stop
        else
          def mixed(channel: Int): Int = round(grey + (channel - grey) * saturation).toInt
          PeriodRamp.Stop(red = mixed(stop.red), green = mixed(stop.green), blue = mixed(stop.blue))

object Certainty:
  val noSay: Certainty = Stated(Finding.Confidence.High)

  def of(level: Option[Finding.Confidence]): Certainty = level.fold(Unstated)(Stated(_))

  def worst(all: Iterable[Certainty]): Certainty =
    all.foldLeft(noSay)((least, next) => if next.rank < least.rank then next else least)

  def read(properties: JsValue): Certainty =
    of(
      properties
        .field("confidence")
        .asText
        .flatMap(word => Finding.Confidence.values.find(level => wire(level) == word))
    )

  def wire(level: Finding.Confidence): String = level match
    case Finding.Confidence.High      => "high"
    case Finding.Confidence.Medium    => "medium"
    case Finding.Confidence.Low       => "low"
    case Finding.Confidence.Contested => "contested"

  private def levelRank(level: Finding.Confidence): Int = level match
    case Finding.Confidence.Contested => 0
    case Finding.Confidence.Low       => 1
    case Finding.Confidence.Medium    => 2
    case Finding.Confidence.High      => 3

  private def saturation(level: Finding.Confidence): Double = level match
    case Finding.Confidence.High      => 1.0
    case Finding.Confidence.Medium    => 0.7
    case Finding.Confidence.Low       => 0.4
    case Finding.Confidence.Contested => 0.3
