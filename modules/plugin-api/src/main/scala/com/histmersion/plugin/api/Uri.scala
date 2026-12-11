package com.histmersion
package plugin.api

import java.net.{URI, URISyntaxException}

import scala.caps.assumeSafe
import scala.language.experimental.captureChecking

@assumeSafe
final class Uri private (private val value: URI):
  def scheme: Option[String] = Option(value.getScheme)
  def host: Option[String] = Option(value.getHost)
  def userInfo: Option[String] = Option(value.getRawUserInfo)
  def resolve(reference: Uri): Uri = new Uri(value.resolve(reference.value).normalize())
  def ascii: String = value.toASCIIString

@assumeSafe
object Uri:
  def parse(text: String): Option[Uri] =
    try Some(new Uri(URI(text.trim)))
    catch case _: URISyntaxException => None
