module.exports = {
  content: ['./index.html','./src/**/*.{js,jsx}'],
  corePlugins: { preflight: false },
  theme: { extend: { colors: { pitch: { 50: '#f3f6f4', 500: '#227653', 900: '#14332e' } } } },
  plugins: [],
}
