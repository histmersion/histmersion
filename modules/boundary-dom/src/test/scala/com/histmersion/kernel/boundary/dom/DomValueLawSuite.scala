package com.histmersion.kernel.boundary.dom

import com.histmersion.kernel.boundary.dom.DomValue.{
  readAttribute,
  readInput,
  readProperty,
  writeAttribute,
  writeInput,
  writeProperty
}
import com.histmersion.kernel.boundary.dom.Marks.{Label, Width}
import munit.FunSuite
import org.scalacheck.{Arbitrary, Gen, Prop, Test}
import org.scalajs.dom.{document, HTMLElement, HTMLInputElement}

final class DomValueLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(200), property)
    assert(result.passed, result.status.toString)

  private def element(): HTMLElement = document.createElement("div") match
    case node: HTMLElement => node
    case _                 => fail("a div is not an HTML element")

  private def input(): HTMLInputElement = document.createElement("input") match
    case node: HTMLInputElement => node
    case _                      => fail("an input is not an HTML input element")

  private val anyLong: Gen[Long] = Gen.oneOf(Arbitrary.arbitrary[Long], Gen.choose(-3L, 3L))
  private val attributeText: Gen[String] = Gen.asciiPrintableStr

  test("a Pure newtype written to an attribute reads back as written"):
    holds(Prop.forAll(attributeText) { raw =>
      Label.parse(raw).toOption.forall { label =>
        val node = element()
        node.writeAttribute("data-label", label)
        node.getAttribute("data-label") == raw && node.readAttribute[Label]("data-label").contains(Right(label))
      }
    })

  test("a constrained newtype reads from an attribute exactly the values its constraint admits"):
    holds(Prop.forAll(anyLong) { raw =>
      val node = element()
      node.setAttribute("data-width", raw.toString)
      val read = node.readAttribute[Width]("data-width")
      Width.parse(raw) match
        case Right(width) => read.contains(Right(width))
        case Left(_)      => read.exists(_.isLeft)
    })

  test("an absent attribute is None, and text that is no number is refused naming the newtype"):
    val node = element()
    assertEquals(node.readAttribute[Width]("data-width"), None)
    node.setAttribute("data-width", "wide")
    node.readAttribute[Width]("data-width") match
      case Some(Left(refusal)) => assertEquals(refusal.newtype.text, "Width")
      case other               => fail(s"read ${other.toString}")

  test("a newtype crosses as a CSS custom property and reads back"):
    holds(Prop.forAll(Gen.choose(1L, 100000L)) { raw =>
      Width.parse(raw).toOption.forall { width =>
        val node = element()
        node.writeProperty("--w", width)
        node.readProperty[Width]("--w").contains(Right(width))
      }
    })

  test("an unset custom property is None"):
    assertEquals(element().readProperty[Width]("--w"), None)

  test("a newtype written into an input's value reads back as written"):
    holds(Prop.forAll(Gen.alphaNumStr) { raw =>
      Label.parse(raw).toOption.forall { label =>
        val field = input()
        field.writeInput(label)
        field.value == raw && field.readInput[Label].contains(label)
      }
    })
