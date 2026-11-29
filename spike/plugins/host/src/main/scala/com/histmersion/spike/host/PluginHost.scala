package com.histmersion.spike.host

import com.histmersion.plugin.*
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import org.ekrich.config.{Config, ConfigFactory, ConfigParseOptions}

import java.util.ServiceLoader
import scala.jdk.CollectionConverters.*

object PluginHost:

  val Root = "histmersion.plugins"

  final case class Loaded(info: PluginInfo, enabled: Boolean, fetcher: Option[SourceFetcher])

  def block(user: Config, defaults: Config, env: Config, id: String): Either[String, Config] =
    val path = s"$Root.$id"
    val own  = if user.hasPath(path) then user.getConfig(path) else ConfigFactory.empty
    try Right(own.withFallback(defaults).withFallback(env).resolve())
    catch case e: org.ekrich.config.ConfigException => Left(s"$path: ${e.getMessage}")

  def unknownBlocks(user: Config, ids: Set[String]): List[String] =
    if !user.hasPath(Root) then Nil
    else user.getConfig(Root).root.keySet.asScala.toList.sorted.filterNot(ids)

  def check(infos: List[PluginInfo], spi: Int): List[String] =
    val dup = infos.groupBy(_.id).collect { case (id, is) if is.size > 1 => s"plugin id '$id' is claimed ${is.size} times" }
    val bad = infos.collect {
      case i if i.spiVersion != spi => s"${i.id}: built for SPI ${i.spiVersion}, this host speaks $spi"
      case i if !i.id.matches("[a-z][a-z0-9-]*") => s"'${i.id}': a plugin id is kebab-case [a-z][a-z0-9-]*"
    }
    (dup ++ bad).toList.sorted

  def digest(entries: List[(String, String)]): String =
    val text = entries.sortBy(_._1).map((n, h) => s"$n $h\n").mkString
    sha256(text.getBytes("UTF-8"))

  def sha256(b: Array[Byte]): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(b).map(x => f"$x%02x").mkString

  def describe(id: String, err: ConfigDecodingError): String = err match
    case ConfigDecodingError.Multiple(errs) => errs.toList.map(describe(id, _)).mkString("; ")
    case e => (s"$Root.$id" :: e.path).mkString(".") + s": ${e.message}"

  def typeCheck(id: String, user: Config, defaults: Config): List[String] =
    import org.ekrich.config.ConfigValueType.*
    val path = s"$Root.$id"
    if !user.hasPath(path) then Nil
    else
      val own = user.getConfig(path)
      own.entrySet.asScala.toList.sortBy(_.getKey).flatMap { e =>
        val k = e.getKey
        val v = e.getValue
        def text = Option(v.unwrapped).map(_.toString.trim).getOrElse("")
        if k == "enabled" then Option.unless(v.valueType == BOOLEAN || text.toBooleanOption.isDefined)(s"$path.enabled must be true or false")
        else if !defaults.hasPath(k) then Some(s"$path.$k: unknown setting (not in the plugin's defaults)")
        else
          val (ok, want) = defaults.getValue(k).valueType match
            case NUMBER  => (v.valueType == NUMBER || v.valueType == STRING && text.toDoubleOption.isDefined, "a number")
            case BOOLEAN => (v.valueType == BOOLEAN || v.valueType == STRING && text.toBooleanOption.isDefined, "true or false")
            case LIST    => (v.valueType == LIST, "a list [ … ]")
            case STRING  => (v.valueType != LIST && v.valueType != OBJECT, "a string")
            case _       => (true, "")
          Option.unless(ok)(s"$path.$k must be $want, not ${v.render(org.ekrich.config.ConfigRenderOptions.concise)}")
      }

  def defaults(p: Plugin): Config =
    ConfigFactory.parseResources(p.getClass.getClassLoader, p.defaultsResource,
      ConfigParseOptions.defaults.setAllowMissing(true))

  def decode(p: SourceFetcherPlugin[?], conf: Config): Either[String, p.Config] =
    p.configReader.from(conf.withoutPath("enabled").root).left.map(describe(p.info.id, _))

  def load(user: Config, env: Config, host: HostServices): Either[List[String], List[Loaded]] =
    val found = ServiceLoader.load(classOf[SourceFetcherPlugin[?]]).iterator.asScala.toList
    check(found.map(_.info), Spi.Version) match
      case errs if errs.nonEmpty => Left(errs)
      case _ =>
        unknownBlocks(user, found.map(_.info.id).toSet)
          .foreach(id => host.log(s"warning: $Root.$id configures no installed plugin — ignored"))
        val results = found.map { p =>
          val defs = defaults(p)
          for
            known    = scala.util.Try(defs.resolve()).getOrElse(defs)
            _       <- typeCheck(p.info.id, user, known) match
                         case Nil  => Right(())
                         case errs => Left(errs.mkString("; "))
            conf    <- block(user, defs, env, p.info.id)
            enabled  = conf.hasPath("enabled") && conf.getBoolean("enabled")
            typed   <- decode(p, conf)
            fetcher <- if enabled then p.create(typed, host).map(Some(_)).left.map(e => s"${p.info.id}: $e")
                       else Right(None)
          yield Loaded(p.info, enabled, fetcher)
        }
        val errs = results.collect { case Left(e) => e }
        if errs.nonEmpty then Left(errs) else Right(results.collect { case Right(l) => l })
