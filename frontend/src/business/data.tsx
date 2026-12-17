import { createContext, useContext, type ReactNode } from 'react'
import type { WorkspaceData } from './models'

const WorkspaceContext = createContext<WorkspaceData | null>(null)

export function WorkspaceProvider({ children, source }: { children: ReactNode; source: WorkspaceData }) {
  return <WorkspaceContext.Provider value={source}>{children}</WorkspaceContext.Provider>
}

export function useWorkspace() {
  const source = useContext(WorkspaceContext)
  if (!source) throw new Error('Workspace data source is missing.')
  return source
}
