import { setup, type Preview } from '@storybook/vue3-vite'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'

setup(app => {
  app.use(ElementPlus)
})

const preview: Preview = {
  parameters: { layout: 'centered' }
}

export default preview
