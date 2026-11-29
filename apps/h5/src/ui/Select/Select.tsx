import { Select } from '@base-ui/react/select'
import type { ReactNode } from 'react'
import styles from './Select.module.css'

export type SelectOption = { value: string; label: string }

export function SelectField({ value, onValueChange, options, label }: {
  value: string
  onValueChange: (value: string) => void
  options: SelectOption[]
  label?: ReactNode
}) {
  return (
    <Select.Root
      items={options}
      value={value}
      onValueChange={(next) => onValueChange(String(next))}
    >
      {label && <Select.Label className={styles.label}>{label}</Select.Label>}
      <Select.Trigger className={styles.trigger}>
        <Select.Value />
        <Select.Icon className={styles.icon}>▾</Select.Icon>
      </Select.Trigger>
      <Select.Portal>
        <Select.Positioner sideOffset={4} className={styles.positioner}>
          <Select.Popup className={styles.popup}>
            {options.map((option) => (
              <Select.Item key={option.value} value={option.value} className={styles.item}>
                <Select.ItemText>{option.label}</Select.ItemText>
                <Select.ItemIndicator className={styles.indicator}>✓</Select.ItemIndicator>
              </Select.Item>
            ))}
          </Select.Popup>
        </Select.Positioner>
      </Select.Portal>
    </Select.Root>
  )
}
