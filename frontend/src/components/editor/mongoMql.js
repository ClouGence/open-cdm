/**
 * Formats MongoDB Shell / MQL statements by pretty-printing JSON/EJSON arguments.
 */
export function formatMongoMql(mql, indentSize = 4) {
  if (typeof mql !== 'string' || !mql.trim()) return mql;
  return splitTopLevel(mql, ';', true)
    .map((s) => s.trim())
    .filter(Boolean)
    .map((stmt) => formatSingleMongoStatement(stmt, indentSize))
    .join('\n\n');
}

function splitTopLevel(input, delimiter, keepDelimiter = false) {
  const parts = [];
  let current = '';
  let depthParen = 0;
  let depthBrace = 0;
  let depthBracket = 0;
  let quote = null;
  let escaped = false;

  for (let i = 0; i < input.length; i++) {
    const ch = input[i];
    if (quote) {
      current += ch;
      if (escaped) escaped = false;
      else if (ch === '\\') escaped = true;
      else if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") quote = ch;
    else if (ch === '(') depthParen += 1;
    else if (ch === ')') depthParen = Math.max(0, depthParen - 1);
    else if (ch === '{') depthBrace += 1;
    else if (ch === '}') depthBrace = Math.max(0, depthBrace - 1);
    else if (ch === '[') depthBracket += 1;
    else if (ch === ']') depthBracket = Math.max(0, depthBracket - 1);
    else if (ch === delimiter && depthParen === 0 && depthBrace === 0 && depthBracket === 0) {
      parts.push(keepDelimiter ? current + ch : current);
      current = '';
      continue;
    }
    current += ch;
  }
  if (current.length > 0 || !keepDelimiter) {
    parts.push(current);
  }
  return parts;
}

function findMatchingOpenParen(str, closeIdx) {
  let depth = 0;
  let quote = null;
  let escaped = false;
  for (let i = closeIdx; i >= 0; i--) {
    const ch = str[i];
    if (quote) {
      if (ch === quote && !escaped) quote = null;
      escaped = ch === '\\' && !escaped;
      continue;
    }
    if (ch === '"' || ch === "'") quote = ch;
    else if (ch === ')') depth += 1;
    else if (ch === '(' && --depth === 0) return i;
  }
  return -1;
}

function formatLooseMongoLiteral(input, indentSize) {
  const trimmed = input.trim();
  if (!trimmed.startsWith('{') && !trimmed.startsWith('[')) return null;
  const unit = ' '.repeat(indentSize);
  let out = '';
  let level = 0;
  let depthParen = 0;
  let quote = null;
  let escaped = false;

  for (let i = 0; i < trimmed.length; i++) {
    const ch = trimmed[i];
    if (quote) {
      out += ch;
      if (escaped) escaped = false;
      else if (ch === '\\') escaped = true;
      else if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") {
      quote = ch;
      out += ch;
      continue;
    }
    if (ch === '(') depthParen += 1;
    else if (ch === ')') depthParen = Math.max(0, depthParen - 1);
    if (depthParen > 0 || ch === '(' || ch === ')') {
      out += ch;
      continue;
    }
    if (ch === '{' || ch === '[') {
      const next = trimmed.slice(i + 1).trimStart()[0];
      out += (ch === '{' && next === '}') || (ch === '[' && next === ']') ? ch : `${ch}\n${unit.repeat(++level)}`;
    } else if (ch === '}' || ch === ']') {
      const prev = out.trimEnd().slice(-1);
      out =
        (ch === '}' && prev === '{') || (ch === ']' && prev === '[')
          ? out.trimEnd() + ch
          : `${out.trimEnd()}\n${unit.repeat((level = Math.max(0, level - 1)))}${ch}`;
    } else if (ch === ',') {
      out = `${out.trimEnd()},\n${unit.repeat(level)}`;
    } else if (ch === ':') {
      out = `${out.trimEnd()}: `;
    } else if (/\s/.test(ch)) {
      if (out.length > 0 && !/[\s\n]/.test(out[out.length - 1])) out += ' ';
    } else {
      out += ch;
    }
  }
  return out;
}

function formatStructuredArg(arg, indentSize) {
  try {
    const parsed = JSON.parse(arg);
    if (parsed && typeof parsed === 'object') {
      return JSON.stringify(parsed, null, indentSize);
    }
    return null;
  } catch {
    return formatLooseMongoLiteral(arg, indentSize);
  }
}

function formatMongoCallSegment(segment, indentSize) {
  const trimmed = segment.trim();
  if (!trimmed.endsWith(')')) return trimmed;
  const openIdx = findMatchingOpenParen(trimmed, trimmed.length - 1);
  if (openIdx <= 0) return trimmed;
  const prefix = trimmed.slice(0, openIdx);
  const rawArgs = trimmed.slice(openIdx + 1, -1).trim();
  if (!rawArgs) return `${prefix}()`;

  const indent = ' '.repeat(indentSize);
  let hasStructuredArg = false;
  const formattedArgs = splitTopLevel(rawArgs, ',')
    .map((arg) => arg.trim())
    .filter(Boolean)
    .map((arg) => {
      const pretty = formatStructuredArg(arg, indentSize);
      if (!pretty) return `${indent}${arg}`;
      hasStructuredArg = true;
      return pretty
        .split('\n')
        .map((line) => `${indent}${line}`)
        .join('\n');
    });

  return hasStructuredArg ? `${prefix}(\n${formattedArgs.join(',\n')}\n)` : trimmed;
}

function formatSingleMongoStatement(stmt, indentSize) {
  const hasSemi = stmt.endsWith(';');
  const body = hasSemi ? stmt.slice(0, -1).trim() : stmt.trim();
  const suffix = hasSemi ? ';' : '';

  if (!body.endsWith(')')) {
    const pretty = formatStructuredArg(body, indentSize);
    return pretty ? pretty + suffix : stmt;
  }
  return (
    splitTopLevel(body, '.')
      .map((part) => formatMongoCallSegment(part, indentSize))
      .join('.') + suffix
  );
}
