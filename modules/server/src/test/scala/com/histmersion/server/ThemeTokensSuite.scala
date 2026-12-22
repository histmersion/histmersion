package com.histmersion
package server

import munit.FunSuite

import scala.annotation.tailrec

final class ThemeTokensSuite extends FunSuite:
  final private case class Declaration(blocks: List[String], text: String)

  private val sheet: String =
    val stream = classOf[WebPage].getClassLoader.getResourceAsStream("web/style.css")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  private val colour = """#[0-9a-fA-F]{3,8}\b|\brgba?\(|\bhsla?\(""".r

  private val dark = "@media (prefers-color-scheme: dark)"

  private def declarations(lines: List[String]): Vector[Declaration] =
    @tailrec def loop(rest: List[String], blocks: List[String], found: Vector[Declaration]): Vector[Declaration] =
      rest match
        case Nil          => found
        case line :: tail =>
          val text = line.trim
          if text.endsWith("{") then loop(rest = tail, blocks = text.stripSuffix("{").trim :: blocks, found = found)
          else if text == "}" then loop(rest = tail, blocks = blocks.drop(1), found = found)
          else if text.isEmpty then loop(rest = tail, blocks = blocks, found = found)
          else loop(rest = tail, blocks = blocks, found = found :+ Declaration(blocks, text))
    loop(rest = lines, blocks = Nil, found = Vector.empty)

  private val all: Vector[Declaration] = declarations(sheet.linesIterator.toList)

  private def token(declaration: Declaration): Option[String] =
    Option.when(declaration.text.startsWith("--"))(declaration.text.takeWhile(_ != ':'))

  test("every colour is a token on :root, so a theme is a block that redefines the tokens"):
    val stray = all.filter(declaration =>
      colour.findFirstIn(declaration.text).isDefined &&
        !(token(declaration).isDefined && declaration.blocks.headOption.contains(":root"))
    )
    assertEquals(stray, Vector.empty)

  test("the dark theme redefines only tokens, and only tokens the light theme defines"):
    val light = all.filter(_.blocks == List(":root")).flatMap(token).toSet
    val darkened = all.filter(_.blocks.lastOption.contains(dark))
    assert(darkened.nonEmpty)
    assertEquals(darkened.filterNot(_.blocks == List(":root", dark)), Vector.empty)
    assertEquals(darkened.filter(token(_).isEmpty), Vector.empty)
    assertEquals(darkened.flatMap(token).filterNot(light.contains), Vector.empty)
    assert(darkened.flatMap(token).toSet.contains("--surface"))
