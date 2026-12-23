const test = require('node:test')
const assert = require('node:assert/strict')
const { listEdit, moveTask, renumberList } = require('../desktop/lists.js')
test('Enter continues lists and resets completed tasks', () => {
  for (const [text, insert] of [['09. nine','\n10. '],['  - [X] done','\n  - [ ] '],['[ ] test','\n[ ] '],['2) two','\n3) ']])
    assert.equal(listEdit(text,text.length).insert,insert)
  assert.deepEqual(listEdit('a\n- [ ] ',8),{start:2,insert:''})
  for (const t of ['hello','1.23','\x60\x60\x60\n1. code']) assert.equal(listEdit(t,t.length),undefined)
})
test('moving a task preserves nested content, check state and surrounding prose', () => {
  const a = 'Title\n- [X] A\n  [ ] child\n- [ ] B\n  detail\nEnd'
  const b = 'Title\n- [ ] B\n  detail\n- [X] A\n  [ ] child\nEnd'
  assert.equal(moveTask(a,1,3),b)
  assert.equal(moveTask(b,3,1),a)
  assert.equal(moveTask(a,1,2),a)
})
test('renumberList decreases following numbered items when a preceding line is removed', () => {
  // Middle item deleted directly
  const mid = renumberList('1. Apples\n2. Bananas\n3. Carrots\n4. Dates', '1. Apples\n3. Carrots\n4. Dates', 10)
  assert.equal(mid.text, '1. Apples\n2. Carrots\n3. Dates')
  assert.equal(mid.cursor, 10)

  // Middle item backspaced to blank line, then blank line deleted
  const blankRemoved = renumberList('1. Apples\n\n3. Carrots\n4. Dates', '1. Apples\n3. Carrots\n4. Dates', 9)
  assert.equal(blankRemoved.text, '1. Apples\n2. Carrots\n3. Dates')
  assert.equal(blankRemoved.cursor, 9)

  // First item deleted
  const first = renumberList('1. Apples\n2. Bananas\n3. Carrots', '2. Bananas\n3. Carrots', 0)
  assert.equal(first.text, '1. Bananas\n2. Carrots')
  assert.equal(first.cursor, 0)

  // Multiple items deleted together
  const multi = renumberList('1. A\n2. B\n3. C\n4. D\n5. E', '1. A\n4. D\n5. E', 5)
  assert.equal(multi.text, '1. A\n2. D\n3. E')

  // Parenthesis separator and zero-padding preserved
  assert.equal(renumberList('1) A\n2) B\n3) C', '1) A\n3) C', 5).text, '1) A\n2) C')
  assert.equal(renumberList('01. A\n02. B\n03. C', '01. A\n03. C', 6).text, '01. A\n02. C')
  assert.equal(renumberList('09. A\n10. B\n11. C', '10. B\n11. C', 0).text, '09. B\n10. C')
  assert.equal(renumberList('9. A\n10. B\n11. C', '10. B\n11. C', 0).text, '9. B\n10. C')

  // Indented continuation lines and nested lists
  const nestedChild = renumberList(
    '1. Parent 1\n   1. Child A\n   2. Child B\n   3. Child C\n2. Parent 2',
    '1. Parent 1\n   1. Child A\n   3. Child C\n2. Parent 2',
    26,
  )
  assert.equal(nestedChild.text, '1. Parent 1\n   1. Child A\n   2. Child C\n2. Parent 2')

  const parentWithChild = renumberList(
    '1. First\n   detail\n2. Second\n3. Third\n   note\n4. Fourth',
    '1. First\n   detail\n3. Third\n   note\n4. Fourth',
    19,
  )
  assert.equal(parentWithChild.text, '1. First\n   detail\n2. Third\n   note\n3. Fourth')

  // Back-to-back separate list starting at 1. is not overwritten
  assert.equal(
    renumberList('1. A\n2. B\n3. C\n1. New\n2. Next', '1. A\n3. C\n1. New\n2. Next', 5).text,
    '1. A\n2. C\n1. New\n2. Next',
  )

  // No-op cases: fenced code block, no line removed, standalone list after blank line, replacing with plain text
  assert.equal(renumberList('\x60\x60\x60\n1. A\n2. B\n3. C\n\x60\x60\x60', '\x60\x60\x60\n1. A\n3. C\n\x60\x60\x60', 9), null)
  assert.equal(renumberList('1. A\n3. C', '1. A!\n3. C', 5), null)
  assert.equal(renumberList('\n2. B\n3. C', '2. B\n3. C', 0), null)
  assert.equal(renumberList('1. A\n2. B\n3. C\n4. D', '1. A\nNote\n4. D', 9), null)
})
