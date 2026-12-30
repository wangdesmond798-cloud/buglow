import type { Meta, StoryObj } from '@storybook/vue3-vite'
import FuzzySearch from './FuzzySearch.vue'

const meta = {
  title: 'BugFlow/FuzzySearch',
  component: FuzzySearch,
  args: {
    settings: {
      enabled: true,
      placeholder: '输入关键字模糊查询',
      instant: false
    },
    loading: false,
    embedded: false
  }
} satisfies Meta<typeof FuzzySearch>

export default meta
type Story = StoryObj<typeof meta>

export const Default: Story = {}
export const Loading: Story = { args: { loading: true } }
export const Embedded: Story = { args: { embedded: true } }
