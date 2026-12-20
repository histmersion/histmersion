package com.histmersion
package util.plugins

import domain.kernel.problem.Outcome
import kernel.Newtype
import plugin.api.Plugin

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

final case class ProviderCalled(
    plugin: Plugin.Info.Id,
    operation: ProviderCalled.Operation,
    took: Duration,
    outcome: Option[Outcome]
) derives CanEqual

object ProviderCalled:
  type Operation = Operation.T
  object Operation extends Newtype[String, Pure]:
    def describe: Operation = Operation("info")
    def register: Operation = Operation("register")
    def resolve: Operation = Operation("resolve")
    def fetch: Operation = Operation("fetch")
    def catalogue(member: Catalogue): Operation = carry(s"catalogue.${member.toString.toLowerCase(Locale.ROOT)}")
    def gazetteer(member: Gazetteer): Operation = carry(s"gazetteer.${member.toString.toLowerCase(Locale.ROOT)}")
    def media(member: Media): Operation = carry(s"media.${member.toString.toLowerCase(Locale.ROOT)}")
    def ai(member: Ai): Operation = carry(s"ai.${member.toString.toLowerCase(Locale.ROOT)}")
    def collection(member: Collection): Operation = carry(
      s"collection.${member.toString.toLowerCase(Locale.ROOT)}"
    )

  enum Catalogue derives CanEqual:
    case Describe, Parts, Read, Reread

  enum Gazetteer derives CanEqual:
    case Describe, Fetch

  enum Media derives CanEqual:
    case Describe, Check, Search, SearchEvent, SearchTargets, Complete, CompleteAll, Download

  enum Ai derives CanEqual:
    case Describe, Check, Turn, Models, Doctor, Plan, Login

  enum Collection derives CanEqual:
    case Options, Reach, Search, Item, Original, Cover, Add, Replace, Update, Preview, UpdateAll, Set

  trait Journal:
    def called(call: ProviderCalled): Unit

  object Journal:
    def none: Journal = _ => ()

    final class Kept extends Journal:
      private val calls: AtomicReference[Vector[ProviderCalled]] = AtomicReference(Vector.empty)
      def called(call: ProviderCalled): Unit = { val _ = calls.updateAndGet(_ :+ call) }
      def all: Vector[ProviderCalled] = calls.get()
