package com.histmersion
package server

import java.util.Base64

import scala.io.Source
import scala.util.control.NonFatal

@main def liveTileOrder(): Unit =
  Source.stdin.getLines().foreach { line =>
    val answer = try
      line.split(" ", 2).toList match
        case before :: after :: Nil =>
          val master = Base64.getDecoder.decode(before).toVector
          val next = Base64.getDecoder.decode(after).toVector
          CapturedTileOrder.verdict(next, master) match
            case Some(CatalogueOracle.Verdict.Same)        => "same"
            case Some(CatalogueOracle.Verdict.Intended(_)) => "intended"
            case _                                         => "different"
        case _ => "different"
    catch case NonFatal(_) => "different"
    println(answer)
    System.out.flush()
  }
