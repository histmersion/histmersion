package com.histmersion.kernel.boundary.dom

import com.histmersion.kernel.{Newtype, Refusal}
import org.scalajs.dom.{Element, HTMLElement, HTMLInputElement}

trait DomValue[T]:
  def write(value: T): String
  def read(text: String): Either[Refusal[T], T]

object DomValue:
  given lifted: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: DomText[A]) => DomValue[T]:
    def write(value: T): String = base.write(lift.raw(value))
    def read(text: String): Either[Refusal[T], T] =
      base.read(text).left.map(reason => Refusal[T](lift.typeName, reason)).flatMap(lift.parse)

  extension (element: Element)
    def writeAttribute[T](attribute: String, value: T)(using dom: DomValue[T]): Unit =
      element.setAttribute(attribute, dom.write(value))
    def readAttribute[T](attribute: String)(using dom: DomValue[T]): Option[Either[Refusal[T], T]] =
      Option(element.getAttribute(attribute)).map(dom.read)

  extension (element: HTMLElement)
    def writeProperty[T](property: String, value: T)(using dom: DomValue[T]): Unit =
      element.style.setProperty(property, dom.write(value))
    def readProperty[T](property: String)(using dom: DomValue[T]): Option[Either[Refusal[T], T]] =
      Option(element.style.getPropertyValue(property)).filter(_.nonEmpty).map(dom.read)

  extension (input: HTMLInputElement)
    def writeInput[T](value: T)(using dom: DomValue[T]): Unit = input.value = dom.write(value)
    def readInput[T](using dom: DomValue[T]): Either[Refusal[T], T] = dom.read(input.value)
