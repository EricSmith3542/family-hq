type Props = { checked: boolean; onChange: (checked: boolean) => void }

/** For any form that adds something. Entries are shared unless this is ticked. */
export function PrivateOption({ checked, onChange }: Props) {
  return (
    <label className="private-option">
      <input type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} />
      Private, only I can see it
    </label>
  )
}
