import { Button as BaseButton } from '@base-ui/react/button'
import type { ComponentProps } from 'react'
import styles from './Button.module.css'

type Props = ComponentProps<typeof BaseButton> & {
  variant?: 'primary' | 'secondary'
  size?: 'md' | 'sm'
  block?: boolean
}

export function Button({ variant = 'primary', size = 'md', block, className, type = 'button', ...rest }: Props) {
  const classes = [styles.button, styles[variant], styles[size], block ? styles.block : '', className]
    .filter(Boolean)
    .join(' ')
  return <BaseButton type={type} className={classes} {...rest} />
}
