package com.histmersion
package web.kernel.map

import scala.compiletime.asMatchable
import scala.math.abs
import scala.scalajs.js.{
  native,
  typeOf,
  undefined,
  Any as JsAny,
  Array as JsArray,
  Dictionary as JsDictionary,
  JavaScriptException,
  JSON,
  Object as JsObject
}
import scala.scalajs.js.annotation.JSGlobal

enum JsValue derives CanEqual:
  case Absent
  case Text(text: String)
  case Number(number: Double)
  case Flag(flag: Boolean)
  case Listed(items: Vector[JsValue])
  case Record(fields: Map[String, JsValue])

  def field(name: String): JsValue = this match
    case Record(fields)                                     => fields.getOrElse(name, Absent)
    case Absent | Text(_) | Number(_) | Flag(_) | Listed(_) => Absent

  def asText: Option[String] = this match
    case Text(text)                               => Some(text)
    case Number(number)                           => Some(JsValue.numeral(number))
    case Absent | Flag(_) | Listed(_) | Record(_) => None

  def asNumber: Option[Double] = this match
    case Number(number)                           => Some(number)
    case Text(text)                               => text.trim.toDoubleOption
    case Absent | Flag(_) | Listed(_) | Record(_) => None

  def elements: Vector[JsValue] = this match
    case Listed(items)                                      => items
    case Absent | Text(_) | Number(_) | Flag(_) | Record(_) => Vector.empty

  def entries: Map[String, JsValue] = this match
    case Record(fields)                                     => fields
    case Absent | Text(_) | Number(_) | Flag(_) | Listed(_) => Map.empty

  def updated(name: String, value: JsValue): JsValue = this match
    case Record(fields) => Record(if value == Absent then fields - name else fields.updated(name, value))
    case Absent | Text(_) | Number(_) | Flag(_) | Listed(_) => this

  def toJs: JsAny = this match
    case Absent         => undefined
    case Text(text)     => text
    case Number(number) => number
    case Flag(flag)     => flag
    case Listed(items)  => JsArray(items.map(_.toJs)*)
    case Record(fields) => JsDictionary(fields.toSeq.map((name, value) => name -> value.toJs)*)

object JsValue:
  @native
  @JSGlobal("Reflect")
  private object Properties extends JsObject:
    def get(target: Any, key: String): JsAny = native

  @native
  @JSGlobal("Object")
  private object Names extends JsObject:
    def keys(target: Any): JsArray[String] = native

  private def numeral(number: Double): String =
    if number.isWhole && abs(number) < 1e15 then number.toLong.toString else number.toString

  private def held(value: Any): Boolean = Option(value).isDefined && typeOf(value) == "object"

  def record(fields: (String, JsValue)*): JsValue = Record(fields.filter(_._2 != Absent).toMap)

  def listed(items: JsValue*): JsValue = Listed(items.toVector)

  def of(value: Any): JsValue = value.asMatchable match
    case text: String                    => Text(text)
    case number: Double if !number.isNaN => Number(number)
    case flag: Boolean                   => Flag(flag)
    case items: JsArray[?]               => Listed(items.toVector.map(of))
    case fields if held(fields)          =>
      Record(
        Names.keys(fields).toVector.map(name => name -> of(Properties.get(fields, name))).filter(_._2 != Absent).toMap
      )
    case _ => Absent

  def member(value: Any, name: String): JsValue =
    if held(value) || typeOf(value) == "function" then of(Properties.get(value, name)) else Absent

  def members(values: Any, name: String): Vector[JsValue] = values.asMatchable match
    case items: JsArray[?] => items.toVector.map(item => member(item, name))
    case _                 => Vector.empty

  def features(values: Any): Vector[JsValue] = values.asMatchable match
    case items: JsArray[?] =>
      items.toVector.map(item =>
        record(
          "properties" -> member(item, "properties"),
          "geometry" -> member(item, "geometry")
        )
      )
    case _ => Vector.empty

  def parsed(text: String): JsValue =
    try of(JSON.parse(text))
    catch case _: JavaScriptException => Absent
