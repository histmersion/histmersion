package com.histmersion
package server

import util.console.Console

import java.util.Base64

import scala.io.Source
import scala.util.control.NonFatal

@main def liveTileOrder(): Unit =
  given Console = Console.standard
  Source.stdin.getLines().foreach { line =>
    val answer = try
      line.split(" ", 2).toList match
        case coordinate :: rest :: Nil if coordinate.matches("[0-9]+/[0-9]+/[0-9]+") =>
          val pair = rest.split(" ", 2)
          val master = Base64.getDecoder.decode(pair(0)).toVector
          val next = Base64.getDecoder.decode(pair(1)).toVector
          val verdict = CapturedTileOrder
            .verdict(next = next, master = master)
            .orElse(
              GridTileOrder.verdict(next = next, master = master, coordinate, TestCatalogueDefaults.tileSettings.grid)
            )
          verdict match
            case Some(CatalogueOracle.Verdict.Same)        => "same"
            case Some(CatalogueOracle.Verdict.Intended(_)) => "intended"
            case _                                         => "different"
        case before :: after :: Nil =>
          val master = Base64.getDecoder.decode(before).toVector
          val next = Base64.getDecoder.decode(after).toVector
          CapturedTileOrder.verdict(next = next, master = master) match
            case Some(CatalogueOracle.Verdict.Same)        => "same"
            case Some(CatalogueOracle.Verdict.Intended(_)) => "intended"
            case _                                         => "different"
        case _ => "different"
    catch case NonFatal(_) => "different"
    summon[Console].line(answer)
  }
