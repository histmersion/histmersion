package com.histmersion
package plugins.media

import scala.util.Random

object Answers:
  private val pieces: Vector[String] = Vector(
    "",
    " ",
    "  ",
    "ca. ",
    "ca.",
    "Ca. ",
    "c. ",
    "c.",
    "circa ",
    "about ",
    "approx. ",
    "approximately ",
    "abc. ",
    "late ",
    "late-",
    "Late-",
    "early ",
    "mid-",
    "mid ",
    "middle ",
    "middle-",
    "first half of ",
    "second half of the ",
    "end of ",
    "beginning of ",
    "the ",
    "the",
    "0",
    "1",
    "5",
    "05",
    "5th",
    "1st",
    "2nd",
    "3rd",
    "1th",
    "12",
    "12th",
    "100",
    "305",
    "1196",
    "1550",
    "2250",
    "12345",
    "99999",
    "123456",
    " century",
    "century",
    " Century",
    " centuries",
    " millennium",
    "millennia",
    " millennia",
    " cent",
    " bc",
    "bc",
    " BCE",
    "bce",
    " b.c.",
    " B.C.E.",
    "b.c.e.",
    " bc.e.",
    " ad",
    "ad",
    " a.d.",
    " A.D.",
    " ce",
    " c.e.",
    "c.e.",
    "-",
    " - ",
    "--",
    "- -",
    "–",
    " — ",
    " or ",
    "or",
    " to ",
    " To ",
    "?",
    "/",
    ",",
    ".",
    "x",
    " ",
    "s"
  )

  private val numbers: Vector[String] = Vector("1", "5", "5th", "12", "12th", "305", "1550", "1196", "2nd", "99999")
  private val units: Vector[String] = Vector("", " century", " centuries", " millennium", "millennia")
  private val eras: Vector[String] = Vector("", " bc", " bce", " B.C.", " ad", " A.D.", " ce", " c.e.")
  private val hedges: Vector[String] = Vector("", "ca. ", "c. ", "circa ", "late ", "late-", "mid-", "the ")
  private val joins: Vector[String] = Vector("-", " - ", "–", " or ", " to ", "--", " / ")

  def inputs: Vector[String] =
    val parts =
      for
        hedge <- hedges
        number <- numbers
        unit <- units
        era <- eras
      yield hedge + number + unit + era
    val pairs =
      val random = Random(20261222L)
      Vector.fill(6000)(
        parts(random.nextInt(parts.size)) + joins(random.nextInt(joins.size)) + parts(random.nextInt(parts.size))
      )
    val sequences =
      val random = Random(1550L)
      Vector.fill(12000)(Vector.fill(1 + random.nextInt(6))(pieces(random.nextInt(pieces.size))).mkString)
    (parts ++ pairs ++ sequences).distinct

  def answer(input: String): String =
    FreeTextDates.parse(FreeTextDates.Text(input)).fold("-")((start, end) => s"${start.value}\t${end.value}")

@main def freeTextDateAnswers(output: String): Unit =
  val lines = Answers.inputs.map(input => s"$input\t${Answers.answer(input)}")
  val _ = java.nio.file.Files.write(java.nio.file.Path.of(output), (lines.mkString("\n") + "\n").getBytes("UTF-8"))
