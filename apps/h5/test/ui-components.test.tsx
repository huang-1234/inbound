import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { Button } from '../src/ui/Button/Button'
import { SelectField } from '../src/ui/Select/Select'

describe('ui 基础组件', () => {
  it('Button 渲染文案并响应点击', () => {
    const onClick = vi.fn()
    render(<Button onClick={onClick}>提交</Button>)
    const button = screen.getByRole('button', { name: '提交' })
    expect(button).toHaveAttribute('type', 'button')
    button.click()
    expect(onClick).toHaveBeenCalledTimes(1)
  })

  it('Select 展示当前选中项', () => {
    render(
      <SelectField
        value="zh-CN"
        onValueChange={() => undefined}
        options={[{ value: 'zh-CN', label: 'zh-CN' }, { value: 'en-US', label: 'en-US' }]}
      />,
    )
    expect(screen.getByText('zh-CN')).toBeInTheDocument()
  })
})
