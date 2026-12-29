package com.histmersion
package config.settings

import kernel.boundary.config.NewtypeConfig.given
import util.settings.{Catalogue, Setting}

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.{
  Config,
  ConfigFactory,
  ConfigObject,
  ConfigRenderOptions,
  ConfigResolveOptions,
  ConfigValue,
  ConfigValueFactory,
  ConfigValueType
}

import scala.jdk.CollectionConverters.*

final class ReferenceConf private (text: String):
  def catalogue: Catalogue =
    val parsed = ConfigFactory.parseString(text)
    val resolved = parsed.resolve(ConfigResolveOptions.noSystem)
    val docs = ReferenceDocs.of(text)
    val nodes = ReferenceConf.walk(parsed.root, Vector.empty)
    val settings = nodes.collect { case ReferenceConf.Node(path, value, ReferenceConf.Shape.Leaf) =>
      ReferenceConf.setting(path, value, resolved, docs)
    }
    val sections = nodes.collect { case ReferenceConf.Node(Vector(_, section), value, ReferenceConf.Shape.Block) =>
      docs
        .doc(value.origin.lineNumber, section)
        .map(doc => ReferenceConf.read[Setting.Section](section) -> ReferenceConf.read[Setting.Doc](doc))
    }.flatten
    Catalogue(settings, sections.toMap)

object ReferenceConf:
  def of(text: String): ReferenceConf = ReferenceConf(text)

  def declared(defaults: Config): Vector[Setting] =
    val resolved = defaults.resolve(ConfigResolveOptions.noSystem.setAllowUnresolved(true))
    val docs = ReferenceDocs.of("")
    leaves(defaults.root, Vector.empty).collect { case Node(path, value, Shape.Leaf) =>
      setting(path, value, resolved, docs)
    }

  private def leaves(block: ConfigObject, prefix: Vector[String]): Vector[Node] =
    block.keySet.asScala.toVector.sorted.flatMap { key =>
      block.get(key) match
        case child: ConfigObject => leaves(child, prefix :+ key)
        case value               => Vector(Node(prefix :+ key, value, Shape.Leaf))
    }

  def bundled(loader: ClassLoader): ReferenceConf =
    val stream = loader.getResourceAsStream("reference.conf")
    try ReferenceConf(String(stream.readAllBytes(), "UTF-8"))
    finally stream.close()

  private def openBlocks: Vector[Vector[String]] = Vector(
    Vector("histmersion", "agents", "providers", "claude-code", "env"),
    Vector("histmersion", "plugins"),
    Vector("histmersion", "media", "collections", "per-collection")
  )

  enum Shape derives CanEqual:
    case Leaf, Block

  final case class Node(path: Vector[String], value: ConfigValue, shape: Shape)

  private def walk(block: ConfigObject, prefix: Vector[String]): Vector[Node] =
    block.keySet.asScala.toVector.sortBy(key => block.get(key).origin.lineNumber).flatMap { key =>
      val path = prefix :+ key
      block.get(key) match
        case child: ConfigObject if openBlocks.contains(path) => Vector(Node(path, child, Shape.Block))
        case child: ConfigObject                              => Node(path, child, Shape.Block) +: walk(child, path)
        case value                                            => Vector(Node(path, value, Shape.Leaf))
    }

  private def setting(path: Vector[String], value: ConfigValue, resolved: Config, docs: ReferenceDocs): Setting =
    val name = path.mkString(".")
    val key = read[Setting.Key](name)
    val leaf = path.lastOption.fold(name)(identity)
    val default = Option.when(resolved.hasPath(name))(resolved.getValue(name))
    val declared = default.fold(Setting.Kind.Text)(kind)
    val credential = Catalogue.credential(key, declared)
    Setting(
      key,
      read[Setting.Section](path.lift(1).fold(name)(identity)),
      declared,
      docs.doc(value.origin.lineNumber, leaf).map(read[Setting.Doc]),
      default
        .filter(_ => credential.isEmpty)
        .map(found => read[Setting.Value](found.render(ConfigRenderOptions.concise))),
      docs.variable(value.origin.lineNumber, leaf).map(read[Setting.Variable]),
      Catalogue.change(key),
      credential
    )

  private def kind(value: ConfigValue): Setting.Kind = value.valueType match
    case ConfigValueType.STRING  => Setting.Kind.Text
    case ConfigValueType.NUMBER  => Setting.Kind.Number
    case ConfigValueType.BOOLEAN => Setting.Kind.Flag
    case ConfigValueType.LIST    => Setting.Kind.Items
    case ConfigValueType.OBJECT  => Setting.Kind.Any
    case ConfigValueType.NULL    => Setting.Kind.Any

  private[settings] def read[T](text: String)(using reader: ConfigReader[T]): T =
    reader
      .from(ConfigValueFactory.fromAnyRef(text))
      .fold(refused => throw IllegalStateException(s"reference.conf: ${refused.toString}"), identity)
