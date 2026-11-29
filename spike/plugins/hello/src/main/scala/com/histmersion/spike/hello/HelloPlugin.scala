package com.histmersion.spike.hello

import com.histmersion.plugin.*
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.plugin.PluginConfig.given

final case class HelloConfig(greeting: String, maxItems: Int, mirrors: List[String], greeter: String)
    derives ConfigReader

trait Greeter:
  def greet(who: String): String

final class LoudGreeter extends Greeter:
  def greet(who: String) = s"${who.toUpperCase}!"

final class QuietGreeter extends Greeter:
  def greet(who: String) = s"(${who.toLowerCase})"

final class HelloPlugin extends SourceFetcherPlugin[HelloConfig]:
  val info = PluginInfo("hello", PluginKind.SourceFetcher, "0.1.0", Spi.Version)

  def create(config: HelloConfig, host: HostServices): Either[String, SourceFetcher] =
    scala.util.Try(Class.forName(s"com.histmersion.spike.hello.${config.greeter}")
        .getDeclaredConstructor().newInstance().asInstanceOf[Greeter])
      .toEither.left.map(e => s"greeter '${config.greeter}': ${e.getClass.getSimpleName}: ${e.getMessage}")
      .map { greeter =>
        host.log(s"hello: ${greeter.greet(config.greeting)} max-items=${config.maxItems} mirrors=${config.mirrors.mkString(",")}")
        new SourceFetcher:
          val access = Access.Open
          def fetch(work: WorkKey) =
            work.doi.fold(Fetch.Miss("no DOI"))(d => Fetch.Miss(s"hello has no copy of $d (asked ${config.mirrors.size} mirrors)"))
      }
