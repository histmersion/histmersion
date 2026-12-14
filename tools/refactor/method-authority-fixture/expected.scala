trait Site:
  def exclusive[A](work: A)(using Granted.SettingsWrite): Either[Problems, A]
object Site:
  def exclusive[A](work: A)(using Granted.SettingsWrite): Either[Problems, A] = Right(work)
  def another[A](work: A): Either[Problems, A] = Right(work)
