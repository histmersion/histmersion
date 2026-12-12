package com.histmersion
package kernel.boundary.yaml

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import org.yaml.snakeyaml.{DumperOptions, Yaml as Snake}

import java.lang.{Double as BoxedDouble, Integer as BoxedInt, Long as BoxedLong}
import java.util.{ArrayList as JavaList, LinkedHashMap as JavaMap}

trait Yaml[A]:
  def node(value: A): Yaml.Node

object Yaml:
  final class Node private[yaml] (private[yaml] val written: AnyRef | Null)

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[yaml] def read(key: String): Key = carry(key)

  final class Field private (private[yaml] val key: Key, private[yaml] val node: Node)

  object Field:
    def of[A](key: Key, value: A)(using yaml: Yaml[A]): Field = Field(key, yaml.node(value))

  final case class Mapping(fields: Vector[Field]):
    def note[N, B, C](body: Option[B])(using note: Newtype.Lift[N, String, Pure], text: Newtype.Lift[B, String, C]): N =
      val front = s"---\n${Mapping.dumped(this)}---\n"
      note.carry(body.fold(front)(written => s"$front\n${text.raw(written)}\n"))

  object Mapping:
    private def options: DumperOptions =
      val chosen = DumperOptions()
      chosen.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK)
      chosen.setSplitLines(false)
      chosen

    private[yaml] def map(mapping: Mapping): JavaMap[String, AnyRef | Null] =
      val ordered = JavaMap[String, AnyRef | Null]()
      mapping.fields.foreach(field => ordered.put(Key.lift.raw(field.key), field.node.written))
      ordered

    private[yaml] def dumped(mapping: Mapping): String = Snake(options).dump(map(mapping))

  given lifted: [T, A, C] => (lift: Newtype.Lift[T, A, C], base: Yaml[A]) => Yaml[T] =
    value => base.node(lift.raw(value))

  given string: Yaml[String] = text => Node(text)
  given long: Yaml[Long] = number => Node(BoxedLong.valueOf(number))
  given int: Yaml[Int] = number => Node(BoxedInt.valueOf(number))
  given double: Yaml[Double] = number => Node(BoxedDouble.valueOf(number))

  given optional: [A] => (present: Yaml[A]) => Yaml[Option[A]] =
    value => value.fold(Node(null))(present.node)

  given listed: [A] => (element: Yaml[A]) => Yaml[Vector[A]] = values =>
    val list = JavaList[AnyRef | Null](values.size)
    values.foreach(value => list.add(element.node(value).written))
    Node(list)

  given mapped: Yaml[Mapping] = mapping => Node(Mapping.map(mapping))
