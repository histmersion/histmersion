package com.histmersion.web.kernel.route

trait Addressed[R]:
  def path(route: R): Vector[String]
  def route(path: Vector[String]): Option[R]
  def home: R

object Addressed:
  def segments(pathname: String): Vector[String] = pathname.split('/').toVector.filter(_.nonEmpty)

  def pathname(segments: Vector[String]): String = segments.mkString("/", "/", "")
