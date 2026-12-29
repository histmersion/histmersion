package com.histmersion
package util.settings

final case class Catalogue(settings: Vector[Setting], docs: Map[Setting.Section, Setting.Doc]) derives CanEqual:
  def sections: Vector[Catalogue.Section] =
    settings
      .map(_.section)
      .distinct
      .map(section => Catalogue.Section(section, docs.get(section), settings.filter(_.section == section)))

  def find(key: Setting.Key): Option[Setting] = settings.find(_.key == key)

  def setting(key: Setting.Key): Option[Setting] = find(key).orElse(Catalogue.opened(key))

  def including(declared: Vector[Setting]): Catalogue =
    val known = settings.map(_.key).toSet
    Catalogue(
      settings ++ declared
        .filter(setting =>
          !known
            .contains(setting.key) && setting.key.under(Setting.Key("histmersion.plugins")) == Setting.Placement.Inside
        )
        .distinctBy(_.key),
      docs
    )

object Catalogue:
  trait Plugins:
    def declared: Vector[Setting]

  object Plugins:
    def none: Plugins = new Plugins:
      def declared: Vector[Setting] = Vector.empty

  def openBlocks: Vector[Setting.Key] = Vector(
    Setting.Key("histmersion.agents.providers.claude-code.env"),
    Setting.Key("histmersion.plugins"),
    Setting.Key("histmersion.plugin-host.approved-grants"),
    Setting.Key("histmersion.media.collections.per-collection"),
    Setting.Key("histmersion.people.roles")
  )

  def opened(key: Setting.Key): Option[Setting] =
    openBlocks
      .find(block => key != block && key.under(block) == Setting.Placement.Inside)
      .map { _ =>
        val kind =
          if key.leaf == Setting.Key("enabled") && key
              .under(Setting.Key("histmersion.plugins")) == Setting.Placement.Inside
          then Setting.Kind.Flag
          else Setting.Kind.Any
        Setting(
          key = key,
          section = key.section,
          kind = kind,
          doc = None,
          default = None,
          variable = None,
          change = change(key),
          credential = credential(key, kind)
        )
      }

  final case class Section(id: Setting.Section, doc: Option[Setting.Doc], settings: Vector[Setting]) derives CanEqual

  def change(key: Setting.Key): Setting.Change =
    setOnce.collectFirst { case (prefix, reason) if key.under(prefix) == Setting.Placement.Inside => reason } match
      case Some(reason) => Setting.Change.SetOnce(reason)
      case None         => Setting.Change.Rebuilt

  def credential(key: Setting.Key, kind: Setting.Kind): Option[Setting.Credential] =
    val leaf = key.leaf
    val secret = holdsText(kind) && (secretLeaves.contains(leaf) ||
      secretEndings.exists(ending => leaf.endsWith(ending) == Setting.Placement.Inside))
    Option.when(secret)(
      if key.under(Setting.Key("histmersion.plugins")) == Setting.Placement.Inside then Setting.Credential.Reference
      else Setting.Credential.FromEnvironment
    )

  private def holdsText(kind: Setting.Kind): Boolean = kind match
    case Setting.Kind.Text | Setting.Kind.Any                         => true
    case Setting.Kind.Number | Setting.Kind.Flag | Setting.Kind.Items => false

  private def secretLeaves: Set[Setting.Key] = Set(
    Setting.Key("api-key"),
    Setting.Key("password"),
    Setting.Key("session"),
    Setting.Key("service-account-token"),
    Setting.Key("token"),
    Setting.Key("secret")
  )

  private def secretEndings: List[Setting.Key] =
    List(Setting.Key("-api-key"), Setting.Key("-password"), Setting.Key("-token"))

  private def setOnce: List[(Setting.Key, Setting.Restart)] = List(
    Setting.Key("histmersion.server.host") -> Setting.Restart.Listener,
    Setting.Key("histmersion.server.port") -> Setting.Restart.Listener,
    Setting.Key("histmersion.server.request-timeout-seconds") -> Setting.Restart.RequestTimeout,
    Setting.Key("histmersion.server.shutdown-grace-seconds") -> Setting.Restart.ShutdownGrace,
    Setting.Key("histmersion.runtime") -> Setting.Restart.BundledRuntime,
    Setting.Key("histmersion.http") -> Setting.Restart.Outbound,
    Setting.Key("histmersion.data.credits") -> Setting.Restart.DatasetCredits,
    Setting.Key("histmersion.agents.enabled") -> Setting.Restart.AgentPool,
    Setting.Key("histmersion.agents.max-concurrent-runs") -> Setting.Restart.AgentPoolSize,
    Setting.Key("histmersion.agents.max-llm-calls-in-flight") -> Setting.Restart.LlmCalls,
    Setting.Key("histmersion.converter.parallelism") -> Setting.Restart.OcrPool,
    Setting.Key("histmersion.log.queue-size") -> Setting.Restart.LogQueue,
    Setting.Key("histmersion.auth.trusted-networks") -> Setting.Restart.Access,
    Setting.Key("histmersion.auth.authenticated-networks") -> Setting.Restart.Access,
    Setting.Key("histmersion.auth.refused-networks") -> Setting.Restart.Access,
    Setting.Key("histmersion.auth.proxy-networks") -> Setting.Restart.Access,
    Setting.Key("histmersion.auth.trusted-as") -> Setting.Restart.Access,
    Setting.Key("histmersion.auth.hosts") -> Setting.Restart.Access,
    Setting.Key("histmersion.auth.origins") -> Setting.Restart.Access
  )
