import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import './theme/themes.css'
import { reloadWhenAccountChanges, savedAccount } from './account/account.ts'
import { createAuthenticator, eraseDevice } from './account/session.ts'
import { SignIn } from './account/SignIn.tsx'
import { apiFor } from './api.ts'
import App from './App.tsx'
import { returnFromGoogle } from './subscriptions/gmail.ts'
import { connect, openDatabase } from './sync/database.ts'
import { showTheme } from './theme/themes.ts'

// First, because it takes a secret out of the address, even if nobody is signed in.
returnFromGoogle()
showTheme()
// Some themes follow the device between light and dark.
window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', showTheme)

const root = createRoot(document.getElementById('root')!)
const account = savedAccount()
// Signing in or out reloads the page, so everything below belongs to one person.
reloadWhenAccountChanges()

if (!account) {
  root.render(
    <StrictMode>
      <SignIn />
    </StrictMode>,
  )
} else {
  const database = openDatabase(account)
  const signedOut = () => {
    // Takes the data off the screen first. Reloading tries again if erasing fails.
    root.render(<p role="status">Signing out…</p>)
    eraseDevice(account, database).catch((error) => console.error('Could not erase the data', error))
  }

  if (account.ended) {
    signedOut()
  } else {
    const authenticator = createAuthenticator(signedOut)
    // Not waited for: the page shows this device's copy at once, even with no connection.
    connect(database, authenticator).catch((error) => console.error('Could not start syncing', error))
    root.render(
      <StrictMode>
        <App
          database={database}
          api={apiFor(authenticator)}
          account={account}
          authenticator={authenticator}
          onSignedOut={signedOut}
        />
      </StrictMode>,
    )
  }
}
