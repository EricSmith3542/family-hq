import { type FormEvent, useState } from 'react'
import { UpdateNotice } from '../UpdateNotice.tsx'
import { deviceNameFrom, signIn } from './account.ts'

export function SignIn() {
  const [name, setName] = useState('')
  const [password, setPassword] = useState('')
  const [deviceName, setDeviceName] = useState(() => deviceNameFrom(navigator.userAgent))
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setProblem((await signIn(name, password, deviceName.trim() || 'Device')) ?? '')
    setBusy(false)
  }

  return (
    <main>
      <h1>Family HQ</h1>
      <UpdateNotice />
      <form className="sign-in" onSubmit={submit}>
        <label>
          Name
          <input
            autoComplete="username"
            autoCapitalize="words"
            required
            value={name}
            onChange={(event) => setName(event.target.value)}
          />
        </label>
        <label>
          Password
          <input
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(event) => setPassword(event.target.value)}
          />
        </label>
        <label>
          Name for this device
          <input
            autoComplete="off"
            maxLength={60}
            value={deviceName}
            onChange={(event) => setDeviceName(event.target.value)}
          />
        </label>
        <button type="submit" disabled={busy}>
          Sign in
        </button>
        {problem && <p role="alert">{problem}</p>}
      </form>
      <p>You will stay signed in on this device.</p>
    </main>
  )
}
