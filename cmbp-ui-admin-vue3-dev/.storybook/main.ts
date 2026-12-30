import type { StorybookConfig } from '@storybook/vue3-vite'

const config: StorybookConfig = {
  framework: '@storybook/vue3-vite',
  stories: ['../src/**/*.stories.ts'],
  addons: [
    {
      name: '@storybook/addon-mcp',
      options: { toolsets: { test: false } }
    }
  ],
  features: {
    componentsManifest: true,
    experimentalDocgenServer: true
  }
}

export default config
