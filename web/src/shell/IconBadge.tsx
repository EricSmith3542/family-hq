type Props = {
  /** Very short, such as a number. */
  text: string
  /** The same in words, for screen readers. */
  meaning: string
}

/** The small mark on the corner of an icon. */
export function IconBadge({ text, meaning }: Props) {
  return (
    <span className="badge">
      <span aria-hidden="true">{text}</span>
      <span className="visually-hidden">, {meaning}</span>
    </span>
  )
}
