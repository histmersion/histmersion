package com.histmersion
package util.plugins

import domain.kernel.problem.Problems
import plugin.api.{Credential, Plugin, Settings}
import util.http.Url

import java.util.concurrent.atomic.AtomicReference

final class ProbeConfiguration(
    listed: Vector[Plugin.Info.Id],
    blocks: Map[Plugin.Info.Id, ProbeConfiguration.Written],
    extensions: Vector[Grants.Extension] =
      Vector(Grants.Extension.SecretVaults, Grants.Extension.SourceFetchers, Grants.Extension.SourceCollections)
) extends PluginSet.Configuration:
  def order: Either[Problems, Vector[Plugin.Info.Id]] = Right(listed)

  def configured: Vector[Plugin.Info.Id] = blocks.keys.toVector.sortBy(_.plain)

  def block(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, PluginSet.Block] =
    Right(ProbeConfiguration.Probe(blocks.getOrElse(plugin.id, ProbeConfiguration.Written.off)))

  def approval(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants.Approval] =
    Right(Grants.Approval.Approved)

  def grants(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants] =
    Right(
      Grants(
        Vector(Url.Host("api.zq.example")),
        Vector.empty,
        Vector.empty,
        extensions
      )
    )

object ProbeConfiguration:
  final case class Written(
      on: Boolean,
      references: Map[Settings.Key, PluginSet.Reference],
      unknown: Vector[Settings.Key]
  )

  object Written:
    def off: Written = Written(on = false, references = Map.empty, unknown = Vector.empty)
    def on(references: (Settings.Key, PluginSet.Reference)*): Written =
      Written(on = true, references = references.toMap, unknown = Vector.empty)

  final class Probe(written: Written) extends PluginSet.Block, Settings:
    private val asking = AtomicReference(Map.empty[Credential.Setting, PluginSet.Reference])

    def enabled: Either[Problems, Boolean] = Right(written.on)
    def unknown: Vector[Settings.Key] = written.unknown
    def settings: Settings = this
    def asked: Either[Problems, Map[Credential.Setting, PluginSet.Reference]] = Right(asking.get())

    def text(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Text]] = Right(None)
    def texts(key: Settings.Key): Either[Plugin.Failure, Vector[Settings.Text]] = Right(Vector.empty)
    def number(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Number]] = Right(None)
    def flag(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Flag]] = Right(None)
    def entries(key: Settings.Key): Either[Plugin.Failure, Vector[(Settings.Key, Option[Settings.Text])]] =
      Right(Vector.empty)

    def credential(key: Settings.Key): Either[Plugin.Failure, Option[Credential]] =
      Right(written.references.get(key).map { reference =>
        val setting = Credential.Setting.lift.rewrapped(key)
        val _ = asking.updateAndGet(_.updated(setting, reference))
        Credential(setting)
      })
