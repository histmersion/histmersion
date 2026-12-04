package spike.canary

import spike.caps.*

object SecretLeaks:
  def run(secret: Secret[String]): Unit =
    Composition.run:
      val _ = secret.map: value =>
        summon[Http].get(value)
      ()
