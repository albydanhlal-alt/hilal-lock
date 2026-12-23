import { type ChangeEvent, useEffect, useRef, useState } from 'react'
import './App.css'

type Tab = 'encrypt' | 'decrypt' | 'devices' | 'logs'
type LogEntry = { id: number; action: string; detail: string; time: string }

const MAGIC = 'FALCON/1'
const ITERATIONS = 250_000

function bytesToBase64(bytes: Uint8Array) {
  let binary = ''
  bytes.forEach((byte) => { binary += String.fromCharCode(byte) })
  return btoa(binary)
}

function base64ToBytes(value: string) {
  const binary = atob(value)
  return Uint8Array.from(binary, (character) => character.charCodeAt(0))
}

async function deriveKey(passphrase: string, salt: Uint8Array) {
  const material = await crypto.subtle.importKey(
    'raw',
    new TextEncoder().encode(passphrase),
    'PBKDF2',
    false,
    ['deriveKey'],
  )
  return crypto.subtle.deriveKey(
    { name: 'PBKDF2', salt: salt as BufferSource, iterations: ITERATIONS, hash: 'SHA-256' },
    material,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt'],
  )
}

async function encryptBytes(
  plainBytes: Uint8Array,
  passphrase: string,
  metadata: { name: string; mime: string },
) {
  const salt = crypto.getRandomValues(new Uint8Array(16))
  const iv = crypto.getRandomValues(new Uint8Array(12))
  const key = await deriveKey(passphrase, salt)
  const encrypted = await crypto.subtle.encrypt(
    { name: 'AES-GCM', iv: iv as BufferSource },
    key,
    plainBytes as BufferSource,
  )
  return JSON.stringify({
    magic: MAGIC,
    version: 1,
    alg: 'AES-256-GCM',
    kdf: 'PBKDF2-SHA256',
    iterations: ITERATIONS,
    salt: bytesToBase64(salt),
    iv: bytesToBase64(iv),
    data: bytesToBase64(new Uint8Array(encrypted)),
    name: metadata.name,
    mime: metadata.mime,
    createdAt: new Date().toISOString(),
  })
}

async function decryptEnvelope(payload: string, passphrase: string) {
  const envelope = JSON.parse(payload)
  if (envelope.magic !== MAGIC || envelope.alg !== 'AES-256-GCM') {
    throw new Error('هذه الحزمة ليست حزمة فالكون صالحة')
  }
  const key = await deriveKey(passphrase, base64ToBytes(envelope.salt))
  const decrypted = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: base64ToBytes(envelope.iv) as BufferSource },
    key,
    base64ToBytes(envelope.data) as BufferSource,
  )
  return {
    bytes: new Uint8Array(decrypted),
    name: envelope.name || 'ملف_فك_التشفير',
    mime: envelope.mime || 'application/octet-stream',
  }
}

function downloadText(value: string, filename: string) {
  const blob = new Blob([value], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}

function FalconMark() {
  return (
    <div className="falcon-mark" aria-hidden="true">
      <svg viewBox="0 0 48 48">
        <path d="M38 7 25 11 13 24l7 7 14-14-7 18 10-3 5-13-4-12Z" />
        <path d="M13 24 6 30l10 2 4-1Z" />
      </svg>
    </div>
  )
}

function App() {
  const [tab, setTab] = useState<Tab>('encrypt')
  const [passphrase, setPassphrase] = useState('')
  const [showPassphrase, setShowPassphrase] = useState(false)
  const [text, setText] = useState('')
  const [encryptedText, setEncryptedText] = useState('')
  const [encryptedFilePayload, setEncryptedFilePayload] = useState('')
  const [encryptedFileName, setEncryptedFileName] = useState('')
  const [decryptPayload, setDecryptPayload] = useState('')
  const [decryptedText, setDecryptedText] = useState('')
  const [decryptedImage, setDecryptedImage] = useState('')
  const [status, setStatus] = useState('')
  const [busy, setBusy] = useState(false)
  const fileInputRef = useRef<HTMLInputElement>(null)
  const payloadInputRef = useRef<HTMLInputElement>(null)
  const [logs, setLogs] = useState<LogEntry[]>(() => {
    try {
      return JSON.parse(localStorage.getItem('falcon.logs') || '[]')
    } catch {
      return []
    }
  })

  useEffect(() => {
    localStorage.setItem('falcon.logs', JSON.stringify(logs))
  }, [logs])

  function addLog(action: string, detail: string) {
    setLogs((current) => [{
      id: Date.now(),
      action,
      detail,
      time: new Intl.DateTimeFormat('ar', { dateStyle: 'short', timeStyle: 'short' }).format(new Date()),
    }, ...current].slice(0, 100))
  }

  async function encryptText() {
    if (!passphrase) return setStatus('أدخل كلمة السر أولاً')
    if (!text) return setStatus('اكتب النص المراد تشفيره')
    setBusy(true)
    try {
      const payload = await encryptBytes(new TextEncoder().encode(text), passphrase, {
        name: 'نص_مشفّر.txt',
        mime: 'text/plain',
      })
      setEncryptedText(payload)
      setStatus('تم تشفير النص بنجاح')
      addLog('تشفير نص', 'تمت الحزمة محليًا دون رفعها')
    } catch {
      setStatus('تعذّر تشفير النص')
    } finally {
      setBusy(false)
    }
  }

  async function encryptFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    if (!file) return
    if (!passphrase) {
      event.target.value = ''
      return setStatus('أدخل كلمة السر أولاً')
    }
    setBusy(true)
    setStatus('جارٍ تشفير الملف...')
    try {
      const payload = await encryptBytes(new Uint8Array(await file.arrayBuffer()), passphrase, {
        name: file.name,
        mime: file.type || 'application/octet-stream',
      })
      setEncryptedFilePayload(payload)
      setEncryptedFileName(`${file.name}.falcon`)
      setStatus(`تم تشفير ${file.name} بنجاح`)
      addLog('تشفير ملف', `${file.name} — ${formatBytes(file.size)}`)
    } catch {
      setStatus('تعذّر تشفير الملف')
    } finally {
      setBusy(false)
      event.target.value = ''
    }
  }

  async function decryptTextPayload() {
    if (!passphrase) return setStatus('أدخل كلمة السر أولاً')
    if (!decryptPayload.trim()) return setStatus('الصق الحزمة أو اختر ملفًا مشفرًا')
    setBusy(true)
    setDecryptedText('')
    setDecryptedImage('')
    try {
      const result = await decryptEnvelope(decryptPayload, passphrase)
      if (result.mime.startsWith('text/') || result.mime === 'application/json') {
        setDecryptedText(new TextDecoder().decode(result.bytes))
      } else if (result.mime.startsWith('image/')) {
        const url = URL.createObjectURL(new Blob([result.bytes], { type: result.mime }))
        setDecryptedImage(url)
      }
      setStatus(`تم فك التشفير: ${result.name}`)
      addLog('فك تشفير', result.name)
    } catch {
      setStatus('كلمة السر غير صحيحة أو الحزمة تالفة')
    } finally {
      setBusy(false)
    }
  }

  async function readPayloadFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    if (!file) return
    setDecryptPayload(await file.text())
    setStatus(`تم تحميل ${file.name}`)
    event.target.value = ''
  }

  function downloadEncryptedText() {
    downloadText(encryptedText, 'falcon-text.falcon')
  }

  function downloadEncryptedFile() {
    downloadText(encryptedFilePayload, encryptedFileName)
  }

  async function downloadDecryptedPayload() {
    if (!decryptPayload || !passphrase) return setStatus('أدخل الحزمة وكلمة السر')
    setBusy(true)
    try {
      const result = await decryptEnvelope(decryptPayload, passphrase)
      const url = URL.createObjectURL(new Blob([result.bytes], { type: result.mime }))
      const link = document.createElement('a')
      link.href = url
      link.download = result.name
      link.click()
      URL.revokeObjectURL(url)
      setStatus(`تم تنزيل ${result.name}`)
    } catch {
      setStatus('تعذّر فك تشفير الملف')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <FalconMark />
          <div>
            <strong>FALCON</strong>
            <span>Secure Vault</span>
          </div>
        </div>

        <nav aria-label="التنقل الرئيسي">
          <button className={tab === 'encrypt' ? 'active' : ''} onClick={() => setTab('encrypt')}>
            <span className="nav-icon">▣</span>
            تشفير
          </button>
          <button className={tab === 'decrypt' ? 'active' : ''} onClick={() => setTab('decrypt')}>
            <span className="nav-icon">⌑</span>
            فك التشفير
          </button>
          <button className={tab === 'devices' ? 'active' : ''} onClick={() => setTab('devices')}>
            <span className="nav-icon">◫</span>
            الأجهزة
          </button>
          <button className={tab === 'logs' ? 'active' : ''} onClick={() => setTab('logs')}>
            <span className="nav-icon">≡</span>
            السجل
          </button>
        </nav>

        <div className="security-state">
          <span className="status-dot"></span>
          <div>
            <strong>حماية نشطة</strong>
            <small>AES-256-GCM</small>
          </div>
        </div>
      </aside>

      <main>
        <header>
          <div>
            <p className="eyebrow">محرك التشفير المحلي</p>
            <h1>{tab === 'encrypt' ? 'تشفير المعلومات' : tab === 'decrypt' ? 'فك التشفير' : tab === 'devices' ? 'الأجهزة المصرح لها' : 'سجل العمليات'}</h1>
          </div>
          <div className="header-secret">
            <label htmlFor="global-pass">كلمة السر المشتركة</label>
            <div className="pass-control">
              <input
                id="global-pass"
                type={showPassphrase ? 'text' : 'password'}
                value={passphrase}
                onChange={(event) => setPassphrase(event.target.value)}
                placeholder="أدخل مفتاحك السري"
              />
              <button type="button" onClick={() => setShowPassphrase((shown) => !shown)} aria-label="إظهار كلمة السر">
                {showPassphrase ? '◉' : '○'}
              </button>
            </div>
          </div>
        </header>

        {status && <div className="status-banner">{status}</div>}

        {(tab === 'encrypt' || tab === 'decrypt') && (
          <section className="workspace">
            {tab === 'encrypt' ? (
              <>
                <article className="panel">
                  <div className="panel-heading">
                    <div>
                      <p className="panel-index">01</p>
                      <h2>نص مشفر</h2>
                    </div>
                    <span>TEXT</span>
                  </div>
                  <textarea
                    value={text}
                    onChange={(event) => setText(event.target.value)}
                    placeholder="اكتب النص الذي تريد تشفيره..."
                  />
                  <button className="primary" onClick={encryptText} disabled={busy}>تشفير النص</button>
                  {encryptedText && (
                    <div className="result-box">
                      <p>الحزمة المشفرة جاهزة للإرسال</p>
                      <button onClick={() => navigator.clipboard.writeText(encryptedText)}>نسخ الحزمة</button>
                      <button onClick={downloadEncryptedText}>تنزيل الحزمة</button>
                    </div>
                  )}
                </article>

                <article className="panel">
                  <div className="panel-heading">
                    <div>
                      <p className="panel-index">02</p>
                      <h2>ملف أو صورة</h2>
                    </div>
                    <span>FILE</span>
                  </div>
                  <button className="drop-zone" onClick={() => fileInputRef.current?.click()}>
                    <span className="upload-mark">↑</span>
                    <strong>اختر ملفًا للتشفير</strong>
                    <small>الصورة، المستند، أو أي ملف آخر</small>
                  </button>
                  <input ref={fileInputRef} type="file" hidden onChange={encryptFile} />
                  {encryptedFilePayload && (
                    <div className="result-box">
                      <p>{encryptedFileName}</p>
                      <button onClick={downloadEncryptedFile}>تنزيل .falcon</button>
                    </div>
                  )}
                </article>
              </>
            ) : (
              <>
                <article className="panel wide">
                  <div className="panel-heading">
                    <div>
                      <p className="panel-index">03</p>
                      <h2>استيراد الحزمة المشفرة</h2>
                    </div>
                    <span>DECRYPT</span>
                  </div>
                  <textarea
                    className="payload"
                    value={decryptPayload}
                    onChange={(event) => setDecryptPayload(event.target.value)}
                    placeholder='الصق حزمة JSON أو اختر ملفًا ينتهي بـ .falcon'
                  />
                  <div className="action-row">
                    <button className="secondary" onClick={() => payloadInputRef.current?.click()}>
                      اختر ملفًا مشفرًا
                    </button>
                    <input ref={payloadInputRef} type="file" accept=".falcon,.json,application/json" hidden onChange={readPayloadFile} />
                    <button className="primary" onClick={decryptTextPayload} disabled={busy}>فك التشفير</button>
                    <button className="secondary" onClick={downloadDecryptedPayload} disabled={busy}>تنزيل الملف الأصلي</button>
                  </div>
                  {decryptedText && (
                    <pre className="decrypted-content">{decryptedText}</pre>
                  )}
                  {decryptedImage && (
                    <img className="decrypted-image" src={decryptedImage} alt="الصورة المفكوكة" />
                  )}
                </article>
              </>
            )}
          </section>
        )}

        {tab === 'devices' && (
          <section className="panel-table">
            <div className="panel-heading">
              <div>
                <p className="panel-index">04</p>
                <h2>الجهاز الحالي</h2>
              </div>
              <span>AUTHORIZED</span>
            </div>
            <div className="device-row">
              <div className="device-icon">◫</div>
              <div>
                <strong>فالكون / هذا الجهاز</strong>
                <small>أُنشئ الجلسة في هذا التطبيق</small>
              </div>
              <span className="active-pill">نشط</span>
            </div>
          </section>
        )}

        {tab === 'logs' && (
          <section className="panel-table">
            <div className="panel-heading">
              <div>
                <p className="panel-index">05</p>
                <h2>السجل المحلي</h2>
              </div>
              <button className="text-button" onClick={() => setLogs([])}>مسح السجل</button>
            </div>
            {logs.length === 0 ? (
              <p className="empty-state">لا توجد عمليات مسجلة بعد</p>
            ) : logs.map((entry) => (
              <div className="log-row" key={entry.id}>
                <span className="log-dot"></span>
                <div>
                  <strong>{entry.action}</strong>
                  <small>{entry.detail}</small>
                </div>
                <time>{entry.time}</time>
              </div>
            ))}
          </section>
        )}
      </main>
    </div>
  )
}

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} بايت`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} كيلوبايت`
  return `${(bytes / 1024 / 1024).toFixed(1)} ميجابايت`
}

export default App
