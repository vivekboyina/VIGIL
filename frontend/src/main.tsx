import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import '@fontsource-variable/geist'
import '@fontsource-variable/geist-mono'
import './styles.css'
import { VigilRoutes } from './business/Routes'
import { SessionProvider } from './business/session'
import { ApiError } from './business/api'

const client = new QueryClient()
client.setQueryDefaults(['workspace'], {
  staleTime: 10000,
  refetchInterval: 30000,
  retry: (count, error) =>
    count < 1 && error instanceof ApiError && (error.status === 0 || error.status >= 500),
})
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={client}>
      <BrowserRouter basename={import.meta.env.BASE_URL}>
        <SessionProvider>
          <VigilRoutes />
        </SessionProvider>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
)
