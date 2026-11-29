package com.histmersion.plugin

import hearth.kindlings.sconfigderivation.ConfigReader

enum PluginKind:
  case SourceFetcher, MediaCollection, EventCatalogue, Gazetteer

final case class PluginInfo(id: String, kind: PluginKind, version: String, spiVersion: Int)

object Spi:
  val Version = 1

trait Plugin:
  type Config
  def info: PluginInfo
  def configReader: ConfigReader[Config]
  def defaultsResource: String = s"META-INF/histmersion/plugins/${info.id}.conf"

final case class WorkKey(doi: Option[String], arxiv: Option[String], title: Option[String], year: Option[Int])

final case class FetchedFile(source: String, url: Option[String], bytes: Array[Byte], extension: String)

enum Access:
  case Open
  case Subscription
  case Unauthorised

enum Fetch:
  case Found(file: FetchedFile)
  case Miss(why: String)
  case Refused(why: String)

trait PluginHttp:
  def get(url: String, headers: Map[String, String] = Map.empty): Either[String, Array[Byte]]

trait HostServices:
  def http: PluginHttp
  def log(message: String): Unit

trait SourceFetcher:
  def access: Access
  def fetch(work: WorkKey): Fetch

abstract class SourceFetcherPlugin[C](using reader: ConfigReader[C]) extends Plugin:
  type Config = C
  final def configReader: ConfigReader[C] = reader
  def create(config: C, host: HostServices): Either[String, SourceFetcher]
