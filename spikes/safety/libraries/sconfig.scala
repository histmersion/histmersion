package safety.library.sconfigprobe

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigFactory

final case class Settings(port: Int, url: String) derives ConfigReader

object SconfigProbe:
  def parse(text: String): Either[String, Settings] =
    summon[ConfigReader[Settings]].from(ConfigFactory.parseString(text).root).left.map(_.toString)
