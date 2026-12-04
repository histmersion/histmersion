package spike.canary

import spike.caps.*

object GrantEscapes:
  def run(): String =
    val later = Operations.handle[String, () => String](() => summon[Granted[String]].toString)
    later()
