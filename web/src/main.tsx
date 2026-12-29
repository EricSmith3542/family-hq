import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import { apiFor } from './api.ts'
import App from './App.tsx'
import { connect, openDatabase } from './sync/database.ts'
import { personFrom } from './sync/people.ts'
import { returnFromGoogle } from './subscriptions/gmail.ts'

// First, because it puts back the address that says who this is.
returnFromGoogle()
const person = personFrom(window.location.search)
const database = openDatabase(person)
const api = apiFor(person)
// Not waited for: the page shows this device's copy at once, even with no connection.
connect(database, person).catch((error) => console.error('Could not start syncing', error))

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App database={database} api={api} person={person} />
  </StrictMode>,
)
