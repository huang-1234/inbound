import { Input as BaseInput } from '@base-ui/react/input'
import type { ComponentProps } from 'react'
import styles from './Input.module.css'

export function Input({ className, ...rest }: ComponentProps<typeof BaseInput>) {
  return <BaseInput className={[styles.input, className].filter(Boolean).join(' ')} {...rest} />
}
