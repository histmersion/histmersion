object TestGroups {

  def groupDbUrl(base: String, group: String): String = {
    val (path, query) = base.indexOf('?') match {
      case -1 => (base, "")
      case i  => (base.substring(0, i), base.substring(i))
    }
    val slash = path.lastIndexOf('/')
    val name = path.substring(slash + 1)
    val stem = name.stripSuffix("_test")
    val tag = group.toLowerCase.map(c => Some(c).filter(_.isLetterOrDigit).getOrElse('_'))
    s"${path.substring(0, slash + 1)}${stem}_${tag}_test$query"
  }

  def split[A](items: Seq[A], n: Int)(name: A => String, weight: String => Double): Seq[Seq[A]] = {
    val k = math.max(1, math.min(n, items.size))
    val buckets = Array.fill(k)(Vector.empty[A])
    val load = Array.fill(k)(0.0)
    items.sortBy(a => (-weight(name(a)), name(a))).foreach { a =>
      val i = load.indices.minBy(j => (load(j), j))
      buckets(i) = buckets(i) :+ a
      load(i) += weight(name(a))
    }
    buckets.toSeq.filter(_.nonEmpty).map(_.sortBy(name))
  }

  def weights(lines: Seq[String]): Map[String, Double] =
    lines
      .map(_.trim)
      .filter(l => l.nonEmpty && !l.startsWith("#"))
      .flatMap { l =>
        l.split("\\s+") match {
          case Array(name, secs) => scala.util.Try(secs.toDouble).toOption.filter(_ > 0).map(name -> _)
          case _                 => None
        }
      }
      .toMap

  def forks(env: Option[String], default: Int): Int =
    env.flatMap(s => scala.util.Try(s.trim.toInt).toOption).filter(_ > 0).getOrElse(default)
}
