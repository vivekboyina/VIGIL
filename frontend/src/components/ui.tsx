import { forwardRef, useId, useRef } from 'react'
import type {
  ButtonHTMLAttributes,
  CSSProperties,
  InputHTMLAttributes,
  ReactElement,
  ReactNode,
  TableHTMLAttributes,
} from 'react'
import * as DialogPrimitive from '@radix-ui/react-dialog'
import * as Menu from '@radix-ui/react-dropdown-menu'
import * as Tip from '@radix-ui/react-tooltip'
import {
  Check,
  CircleAlert,
  CircleCheck,
  CircleDashed,
  CirclePause,
  CircleX,
  Inbox,
  LoaderCircle,
  X,
} from 'lucide-react'
import './ui.css'

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'ghost' | 'danger'
  size?: 'default' | 'compact' | 'icon'
  busy?: boolean
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  {
    variant = 'secondary',
    size = 'default',
    busy,
    disabled,
    type = 'button',
    children,
    className = '',
    ...props
  },
  ref,
) {
  return (
    <button
      {...props}
      ref={ref}
      type={type}
      disabled={disabled || busy}
      aria-busy={busy || undefined}
      className={`vg-button vg-button--${variant} vg-button--${size} ${className}`}
    >
      {busy && <LoaderCircle aria-hidden="true" className="vg-spinner" />}
      {children}
    </button>
  )
})

interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string
  hint?: string
  error?: string
}

export const Input = forwardRef<HTMLInputElement, InputProps>(function Input(
  { label, hint, error, id, className = '', 'aria-describedby': describedBy, ...props },
  ref,
) {
  const generatedId = useId()
  const fieldId = id ?? generatedId
  const descriptions = [describedBy, hint && `${fieldId}-hint`, error && `${fieldId}-error`]
    .filter(Boolean)
    .join(' ')
  return (
    <div className="vg-field">
      <label htmlFor={fieldId}>{label}</label>
      <input
        {...props}
        ref={ref}
        id={fieldId}
        aria-describedby={descriptions || undefined}
        aria-invalid={error ? true : props['aria-invalid']}
        className={`vg-input ${className}`}
      />
      {hint && (
        <span className="vg-hint" id={`${fieldId}-hint`}>
          {hint}
        </span>
      )}
      {error && (
        <span className="vg-error-text" id={`${fieldId}-error`}>
          {error}
        </span>
      )}
    </div>
  )
})

interface DialogProps {
  title: string
  description: string
  trigger?: ReactElement
  open?: boolean
  onOpenChange?: (open: boolean) => void
  children: ReactNode
  footer?: ReactNode
}

export function Dialog({
  title,
  description,
  trigger,
  open,
  onOpenChange,
  children,
  footer,
}: DialogProps) {
  const initiator = useRef<HTMLElement | null>(null)
  return (
    <DialogPrimitive.Root open={open} onOpenChange={onOpenChange}>
      {trigger && <DialogPrimitive.Trigger asChild>{trigger}</DialogPrimitive.Trigger>}
      <DialogPrimitive.Portal>
        <DialogPrimitive.Overlay className="vg-dialog-overlay" />
        <DialogPrimitive.Content
          className="vg-dialog"
          onOpenAutoFocus={(event) => {
            initiator.current =
              document.activeElement instanceof HTMLElement ? document.activeElement : null
            const input =
              event.currentTarget instanceof HTMLElement
                ? event.currentTarget.querySelector('input')
                : null
            if (input) {
              event.preventDefault()
              input.focus()
            }
          }}
          onCloseAutoFocus={(event) => {
            if (initiator.current?.isConnected && initiator.current !== document.body) {
              event.preventDefault()
              initiator.current.focus()
            }
          }}
        >
          <header className="vg-dialog-heading">
            <DialogPrimitive.Title>{title}</DialogPrimitive.Title>
            <DialogPrimitive.Description>{description}</DialogPrimitive.Description>
          </header>
          <DialogPrimitive.Close asChild>
            <Button variant="ghost" size="icon" className="vg-dialog-close" aria-label="Close dialog">
              <X />
            </Button>
          </DialogPrimitive.Close>
          <div className="vg-dialog-body">{children}</div>
          {footer && <footer className="vg-dialog-footer">{footer}</footer>}
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  )
}

export const DialogClose = DialogPrimitive.Close

interface DropdownItem {
  label: string
  onSelect: () => void
  disabled?: boolean
  checked?: boolean
  icon?: ReactNode
}

interface DropdownProps {
  trigger: ReactElement
  items: DropdownItem[]
  label?: string
  align?: 'start' | 'center' | 'end'
}

export function Dropdown({ trigger, items, label, align = 'end' }: DropdownProps) {
  return (
    <Menu.Root>
      <Menu.Trigger asChild>{trigger}</Menu.Trigger>
      <Menu.Portal>
        <Menu.Content
          className="vg-menu"
          sideOffset={6}
          collisionPadding={12}
          align={align}
          aria-label={label}
        >
          {label && <Menu.Label className="vg-menu-label">{label}</Menu.Label>}
          {items.map(({ label: name, onSelect, disabled, checked, icon }) => {
            const contents = (
              <>
                {icon && (
                  <span aria-hidden="true" className="vg-menu-icon">
                    {icon}
                  </span>
                )}
                {name}
              </>
            )
            const props = { disabled, onSelect, className: 'vg-menu-item', textValue: name }
            return checked === undefined ? (
              <Menu.Item key={name} {...props}>
                {contents}
              </Menu.Item>
            ) : (
              <Menu.CheckboxItem key={name} {...props} checked={checked}>
                {contents}
                <Menu.ItemIndicator className="vg-menu-check">
                  <Check aria-hidden="true" />
                </Menu.ItemIndicator>
              </Menu.CheckboxItem>
            )
          })}
        </Menu.Content>
      </Menu.Portal>
    </Menu.Root>
  )
}

export function Tooltip({ label, children }: { label: string; children: ReactElement }) {
  return (
    <Tip.Provider delayDuration={250}>
      <Tip.Root>
        <Tip.Trigger asChild>{children}</Tip.Trigger>
        <Tip.Portal>
          <Tip.Content className="vg-tooltip" sideOffset={6} collisionPadding={8}>
            {label}
          </Tip.Content>
        </Tip.Portal>
      </Tip.Root>
    </Tip.Provider>
  )
}

export function Table({
  caption,
  children,
  className = '',
  ...props
}: TableHTMLAttributes<HTMLTableElement> & { caption: string }) {
  return (
    <div className="vg-table-wrap">
      <table {...props} className={`vg-table ${className}`}>
        <caption className="vg-visually-hidden">{caption}</caption>
        {children}
      </table>
    </div>
  )
}

const states = {
  UP: { icon: CircleCheck, label: 'Operational' },
  DOWN: { icon: CircleX, label: 'Incident' },
  PAUSED: { icon: CirclePause, label: 'Paused' },
  UNKNOWN: { icon: CircleDashed, label: 'Unknown' },
}
export type MonitorState = keyof typeof states

export function StatusIndicator({ state, label }: { state: MonitorState; label?: string }) {
  const { icon: Icon, label: defaultLabel } = states[state]
  return (
    <span className="vg-status" data-state={state}>
      <Icon aria-hidden="true" />
      {label ?? defaultLabel}
    </span>
  )
}

export function Skeleton({
  label,
  width,
  className = '',
}: {
  label?: string
  width?: CSSProperties['width']
  className?: string
}) {
  return (
    <span
      className={`vg-skeleton ${className}`}
      style={{ width }}
      aria-hidden={label ? undefined : true}
      role={label ? 'status' : undefined}
    >
      {label && <span className="vg-visually-hidden">{label}</span>}
    </span>
  )
}

interface FeedbackProps {
  kind: 'error' | 'empty' | 'success'
  title: string
  description?: string
  action?: ReactNode
}

export function Feedback({ kind, title, description, action }: FeedbackProps) {
  const Icon = { error: CircleAlert, empty: Inbox, success: CircleCheck }[kind]
  return (
    <div className="vg-feedback" data-kind={kind}>
      <Icon className="vg-feedback-icon" aria-hidden="true" />
      <div
        className="vg-feedback-content"
        role={kind === 'error' ? 'alert' : kind === 'success' ? 'status' : undefined}
      >
        <strong>{title}</strong>
        {description && <p>{description}</p>}
      </div>
      {action && <div className="vg-feedback-action">{action}</div>}
    </div>
  )
}
