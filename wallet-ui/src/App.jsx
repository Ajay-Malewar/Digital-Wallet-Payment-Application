import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api.js'

// State that survives a page refresh (kept per browser tab)
function useSaved(name, start) {
  const [value, setValue] = useState(() => sessionStorage.getItem(name) ?? start)
  useEffect(() => { sessionStorage.setItem(name, value) }, [name, value])
  return [value, setValue]
}

// Runs a form submit and shows any error
function Form({ title, button, done, onSubmit, children }) {
  const [ok, setOk] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  async function submit(e) {
    e.preventDefault()
    const form = e.currentTarget
    setError('')
    setOk('')
    setBusy(true)
    try {
      await onSubmit(Object.fromEntries(new FormData(form)))
      form.reset()
      setOk(done || '')
    } catch (err) {
      setError(err.message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <form className="card" onSubmit={submit}>
      <h2>{title}</h2>
      {children}
      <button disabled={busy}>{busy ? 'Please wait…' : button}</button>
      {error && <p className="error">{error}</p>}
      {ok && <p className="ok">✓ {ok}</p>}
    </form>
  )
}

function Auth({ onLogin }) {
  const [register, setRegister] = useState(false)
  async function submit(v) {
    if (register) await api('/auth/register', { body: v })
    const login = await api('/auth/login', { body: { email: v.email, password: v.password } })
    onLogin(login.accessToken)
  }
  return (
    <>
      <Form title={register ? 'Create account' : 'Log in'} button={register ? 'Register' : 'Log in'} onSubmit={submit}>
        {register && <input name="fullName" placeholder="Full name" required />}
        {register && <input name="phone" placeholder="Phone, e.g. +919876543210" required />}
        <input name="email" type="email" placeholder="Email" required />
        <input name="password" type="password" placeholder="Password" required />
      </Form>
      <button className="link" onClick={() => setRegister(!register)}>
        {register ? 'I already have an account' : 'Create an account'}
      </button>
    </>
  )
}

// Built from real data, so the AI model cannot change the numbers
function HistoryTable({ rows }) {
  if (rows.length === 0) return <p>No transactions yet.</p>
  const cell = { padding: '6px 4px', borderBottom: '1px solid #ddd', textAlign: 'left', whiteSpace: 'nowrap' }
  return (
    <div style={{ overflowX: 'auto', minWidth: 0 }}>
      <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 12 }}>
        <thead>
          <tr>{['Txn ID', 'Date', 'Time', 'Sender', 'Amount'].map((h) => <th key={h} style={cell}>{h}</th>)}</tr>
        </thead>
        <tbody>
          {rows.map((t) => {
            const out = t.entryType === 'DEBIT'
            const date = new Date(t.createdAt)
            return (
              <tr key={t.transactionId}>
                <td style={cell}>{t.transactionId}</td>
                <td style={cell}>{date.toLocaleDateString('en-GB')}</td>
                <td style={cell}>{date.toLocaleTimeString('en-IN')}</td>
                <td style={cell}>{t.transactionType === 'TOPUP' ? 'Top-up' : out ? 'You' : `Wallet ${t.counterpartyWalletId}`}</td>
                <td style={cell} className={out ? 'out' : 'in'}>{out ? '−' : '+'}{Number(t.amount).toFixed(2)}</td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}

function Dashboard({ token, onExpire }) {
  const [wallet, setWallet] = useState()
  const [items, setItems] = useState([])
  const [chat, setChat] = useState([])
  const [tab, setTab] = useSaved('tab', 'Send')
  const [copied, setCopied] = useState(false)
  const [error, setError] = useState('')
  const pending = useRef({})

  const refresh = useCallback(async () => {
    try {
      setWallet(await api('/wallets/me', { token }))
      setItems((await api('/transactions?size=10', { token })).items)
      setError('')
    } catch (err) {
      if (err.message.includes('(401)')) onExpire() // token expired
      else setError(err.message)
    }
  }, [token, onExpire])

  // Load now, then every 10 seconds so money from others shows up
  useEffect(() => {
    refresh()
    const timer = setInterval(refresh, 10000)
    return () => clearInterval(timer)
  }, [refresh])

  // Retrying the same payment reuses its key, so money moves only once
  async function pay(path, body) {
    const id = path + JSON.stringify(body)
    pending.current[id] ??= crypto.randomUUID()
    await api(path, { token, body, key: pending.current[id] })
    delete pending.current[id]
    await refresh()
  }

  return (
    <>
      <div className="hero">
        <span>Available balance</span>
        <p className="balance">{wallet ? `${wallet.currency} ${Number(wallet.balance).toFixed(2)}` : '…'}</p>
        {wallet && (
          <button onClick={() => navigator.clipboard.writeText(String(wallet.id)).then(() => setCopied(true))}>
            {copied ? '✓ Copied' : `Wallet ID ${wallet.id} · Copy`}
          </button>
        )}
      </div>
      {error && <p className="error">{error}</p>}
      <nav>
        {Object.entries({ Send: '💸', 'Top up': '➕', History: '🧾', Assistant: '💬' }).map(([name, icon]) => (
          <button key={name} className={tab === name ? 'active' : ''} onClick={() => setTab(name)}>
            <span>{icon}</span>{name}
          </button>
        ))}
      </nav>
      <div hidden={tab !== 'Top up'}>
        <Form title="Add money" button="Add money" done="Money added"
          onSubmit={(v) => pay('/wallets/me/topup', { amount: Number(v.amount) })}>
          <input name="amount" type="number" min="0.01" step="0.01" placeholder="Amount" required />
          <div className="chips">
            {[100, 500, 1000].map((n) => (
              <button type="button" key={n} onClick={(e) => { e.currentTarget.form.amount.value = n }}>+{n}</button>
            ))}
          </div>
        </Form>
      </div>
      <div hidden={tab !== 'Send'}>
        <Form title="Send money" button="Send now" done="Money sent"
          onSubmit={(v) => pay('/transfers', { toWalletId: Number(v.to), amount: Number(v.amount) })}>
          <label>To wallet ID<input name="to" type="number" min="1" placeholder="e.g. 12" required /></label>
          <label>Amount<input name="amount" type="number" min="0.01" step="0.01" placeholder="0.00" required /></label>
        </Form>
      </div>
      <div className="card" hidden={tab !== 'History'}>
        <h2>Recent transactions</h2>
        {items.length === 0 && <p className="muted">No transactions yet. Add money to get started.</p>}
        {items.map((t) => (
          <div className="row" key={t.transactionId}>
            <span className={`icon ${t.entryType === 'DEBIT' ? 'out' : 'in'}`}>{t.entryType === 'DEBIT' ? '↑' : '↓'}</span>
            <div>
              <strong>{t.transactionType === 'TOPUP' ? 'Money added' : t.entryType === 'DEBIT'
                ? `Sent to wallet ${t.counterpartyWalletId}` : `Received from wallet ${t.counterpartyWalletId}`}</strong>
              <small>{new Date(t.createdAt).toLocaleString()}</small>
            </div>
            <strong className={t.entryType === 'DEBIT' ? 'out' : 'in'}>
              {t.entryType === 'DEBIT' ? '−' : '+'}{Number(t.amount).toFixed(2)}
            </strong>
          </div>
        ))}
      </div>
      <div hidden={tab !== 'Assistant'}>
        <Form title="Ask the assistant" button="Ask"
          onSubmit={async (v) => {
            const q = v.message
            // "last 3 transactions", "show my history" and similar get a table
            if (/\b(last|recent|show|list|my)\b|history|statement/i.test(q) && /tra\w*ction|history|statement/i.test(q)) {
              const size = Math.min(Math.max(Number(q.match(/\d+/)?.[0]) || 5, 1), 100)
              const { items } = await api(`/transactions?size=${size}`, { token })
              setChat((c) => [...c, { q, rows: items }])
              return
            }
            const { reply } = await api('/assistant/chat', { token, body: v })
            setChat((c) => [...c, { q, a: reply }])
          }}>
          {chat.length === 0 && <p className="muted">Try “What is my balance?”</p>}
          {chat.map((m, i) => (
            <div className="chat" key={i}><p className="me">{m.q}</p>{m.rows ? <HistoryTable rows={m.rows} /> : <p>{m.a}</p>}</div>
          ))}
          <input name="message" placeholder="Type your question" autoComplete="off" required />
        </Form>
      </div>
    </>
  )
}

export default function App() {
  const [token, setToken] = useSaved('token', '')
  const logout = useCallback(() => setToken(''), [setToken])
  return (
    <main>
      <header>
        <h1>👛 Digital Wallet</h1>
        {token && <button className="link" onClick={logout}>Log out</button>}
      </header>
      {token ? <Dashboard token={token} onExpire={logout} /> : <Auth onLogin={setToken} />}
    </main>
  )
}
