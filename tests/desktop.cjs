// Legacy 1.2.0 regression suite. Run against an extracted Electron release using LILAC_DIST with Playwright available. Uses an isolated library.
const { _electron } = require('playwright')
const { mkdtempSync } = require('node:fs')
const { tmpdir } = require('node:os')
const { join } = require('node:path')
const assert = require('node:assert/strict')
const profile = mkdtempSync(join(tmpdir(), 'lilac-desktop-'))
const executablePath = join(
  process.cwd(),
  process.env.LILAC_DIST || 'dist', 'Lilac Notes-darwin-' + process.arch + '/Lilac Notes.app/Contents/MacOS/Lilac Notes',
)
const launch = () => _electron.launch({ executablePath, args: ['--user-data-dir=' + profile] })
async function run() {
  let app = await launch()
  const errors = []
  try {
    let w = await app.firstWindow()
    w.setDefaultTimeout(3500)
    w.on('pageerror', (e) => {
      errors.push(e)
      console.error(e)
    })
    w.on('console', (m) => {
      if (m.type() === 'error') console.error(m.text().slice(0, 200))
    })
    const click = (selector) => w.click(selector)
    const shot = async (name) => {
      if (!process.env.SCREENSHOTS) return
      await w.waitForTimeout(350)
      await w.screenshot({ path: join(process.env.SCREENSHOTS, name + '.png'), scale: 'css' })
    }
    await w.emulateMedia({ colorScheme: 'light' })
    await shot('emptyMac')
    await click('#newNote')
    await click('#back')
    assert.equal(await w.locator('.card').count(), 0)
    async function add(title, body) {
      await click('#newNote')
      await w.fill('#title', title)
      await w.fill('#body', body)
      await click('#done')
    }
    await add('For Saturday', '[ ] Coffee beans\n[ ] Milk\n[X] Eggs\n[ ] Bread')
    await add(
      'Guitar practice',
      '- Warm up for 5 minutes\n- Work on transitions\n- Record the new bridge',
    )
    await add('Reading list', '[X] The Alchemist\n[ ] The Left Hand of Darkness\n[ ] Educated')
    await add('Print', '```\nprint("Hello")\n```')
    await add('', '> One day at a time.')
    await add(
      'Meeting notes',
      '## Project timeline\n\n- Finalize **wireframes**\n- Assign tasks\n- Review on ==Thursday==',
    )
    await add('Train to Pune', '_Platform 3_\n~~6:15 AM~~  7:05 AM')
    await add('Packing', '[X] Notebook\n[ ] Headphones\n[ ] Passport\n[ ] Charger')
    await click('[data-filter="lists"]')
    assert.equal(await w.locator('.card').count(), 3)
    await click('[data-filter="all"]')
    assert.equal(await w.locator('.card').count(), 8)
    await shot('gridMac')
    await w.selectOption('#sortNotes','custom')
    const cards = w.locator('.card')
    const original = await cards.first().getAttribute('data-id')
    await cards.first().dragTo(cards.nth(1))
    assert.equal(await cards.nth(1).getAttribute('data-id'),original)
    await w.selectOption('#sortNotes','title')
    await w.selectOption('#sortNotes','custom')
    assert.equal(await cards.nth(1).getAttribute('data-id'),original)
    await w.selectOption('#sortNotes','created')
    await click('#layoutToggle')
    await click('#layoutToggle')
    await w.emulateMedia({ colorScheme: 'dark' })
    await shot('darkMac')
    await click('.card:first-child input')
    await click('.card:first-child')
    assert.equal(await w.isVisible('#readBody'), true)
    assert.equal(await w.isChecked('article input >> nth=0'), false)
    await shot('previewMac')
    await w.locator('.grip').first().dragTo(w.locator('#readBody .task').nth(1))
    assert.match(await w.locator('#readBody .task').first().textContent(),/Headphones/)
    await w.locator('.grip').first().dragTo(w.locator('#readBody .task').nth(1))
    await click('#write')
    await click('#body')
    await shot('editorMac')
    const originalBody = await w.inputValue('#body')
    await w.fill('#body', '1. Sample')
    await w.keyboard.press('Enter')
    assert.equal(await w.inputValue('#body'),'1. Sample\n2. ')
    await w.keyboard.press('Enter')
    assert.equal(await w.inputValue('#body'),'1. Sample\n')
    await w.evaluate(async () => {
      const canvas = document.createElement('canvas')
      canvas.width = canvas.height = 4
      const blob = await new Promise(done => canvas.toBlob(done))
      const clipboardData = new DataTransfer()
      clipboardData.items.add(new File([blob], 'image.png', {type:'image/png'}))
      document.querySelector('#body').dispatchEvent(new ClipboardEvent('paste',{clipboardData}))
    })
    await w.waitForFunction(() => document.querySelector('#body').value.includes('!(desktop:'))
    await click('#preview')
    await w.waitForFunction(() => document.querySelector('#readBody img')?.naturalWidth === 4)
    await click('#write')
    await w.fill('#body',originalBody)
    await click('button[title=Next]')
    await click('button[title=Bold]')
    assert.ok((await w.inputValue('#body')).includes('****'))
    await click('#undo')
    await click('#preview')
    await click('#more')
    await click('#togglePin')
    await click('#back')
    await w.locator('.group').first().waitFor()
    await shot('pinnedMac')
    await w.fill('#search', 'Packing')
    assert.equal(await w.locator('.card').count(), 1)
    await click('#clear')
    await w.locator('.card').first().click({ button: 'right' })
    await w.locator('.card').nth(1).click()
    assert.equal(await w.innerText('#count'), '2')
    await click('#trash')
    await click('#accept')
    await w.waitForTimeout(400)
    assert.equal(await w.locator('.card').count(), 6)
    await click('#settings')
    await shot('settingsMac')
    await click('text=Tools')
    await click('#options button:has-text("Trash")')
    await click('#all')
    await click('#restore')
    await w.waitForTimeout(400)
    await click('#cancel')
    await click('#return')
    await click('text=Colors & Styles')
    await shot('colorsMac')
    await click('text=Grid view')
    await click('#return')
    await click('#options button:has-text("Device sync")')
    assert.equal(await w.isVisible('#syncDialog'), true)
    if (process.env.LILAC_LIVE) {
      const { readFileSync } = require('node:fs')
      await click('#selfSection summary')
      await w.fill('#serverUrl', readFileSync('.private/endpoint','utf8').trim())
      await w.fill('#serverOwner', readFileSync('.private/owner','utf8').trim())
      await click('#selfCreate')
      await w.waitForSelector('#pair:not([hidden])',{timeout:12000})
    }
    await click('#close')
    await click('#return')
    if (process.env.LILAC_LIVE) {
      const { Cloud } = require('./legacy/cloud.cjs')
      const { Library } = require('./legacy/library.cjs')
      const peer = new Cloud(new Library(':memory:'))
      await w.evaluate(() => window.notesAPI.sync('show')).then(async ({code}) => {
        try {
          await peer.join(code)
          const note = peer.db.all()[0]
          peer.db.save({...note, title:'Remote update'})
          await peer.refresh()
          await click('#refresh')
          await w.getByText('Remote update',{exact:true}).first().waitFor({timeout:10000})
          await w.waitForSelector('#refresh:enabled')
          peer.db.save({...peer.db.all()[0], title:'Second update'})
          await peer.refresh()
          await app.evaluate(({ Menu }) => {
            const view = Menu.getApplicationMenu().items.find(i => i.label === 'View')
            view.submenu.items.find(i => i.label === 'Refresh Notes').click()
          })
          await w.getByText('Second update',{exact:true}).first().waitFor({timeout:10000})
          await w.waitForSelector('#refresh:enabled')
        } finally {
          await w.evaluate(() => window.notesAPI.sync('cloud-stop'))
        }
      })
    }
    assert.equal(await w.locator('.card').count(), 8)
    assert.deepEqual(errors, [])
    await app.close()
    app = await launch()
    w = await app.firstWindow()
    await w.locator('.card').first().waitFor({ timeout: 3000 })
    assert.equal(await w.locator('.card').count(), 8)
    assert.equal(
      await w
        .locator('.card')
        .first()
        .evaluate((el) => el.clientWidth === el.parentElement.clientWidth),
      true,
    )
    console.log('Packaged desktop interaction checks passed')
  } finally {
    await app.close()
  }
}
run().catch((error) => {
  console.error(error)
  process.exitCode = 1
})
