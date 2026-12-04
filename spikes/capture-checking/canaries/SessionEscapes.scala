package spike.canary

import spike.caps.*

object SessionEscapes:
  def run(): String =
    val reuse = Processes.session("ocr")(() => summon[ProcessSession].send("page 2"))
    reuse()
