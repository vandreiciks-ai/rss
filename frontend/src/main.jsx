import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './App'
import { upgradeLegacyHash } from './router'
import './index.css'

upgradeLegacyHash()

ReactDOM.createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
)
