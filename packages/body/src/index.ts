import mineflayer, { type Bot } from 'mineflayer'
import pathfinderPlugin from 'mineflayer-pathfinder'
import { config } from './config.ts'
import { sendTickEndAfterMoves } from './tickEnd.ts'

const { pathfinder, Movements, goals } = pathfinderPlugin

const RECONNECT_BASE_MS = 5_000
const RECONNECT_MAX_MS = 5 * 60_000
const STABLE_MS = 60_000
const ARRIVED = 2

let failures = 0
let current: Bot | undefined
let shuttingDown = false

function log(...parts: unknown[]): void {
  console.log(new Date().toISOString(), ...parts)
}

function connect(): void {
  log(`connecting to ${config.host}:${config.port} as ${config.username} (${config.version})`)
  const bot = mineflayer.createBot({
    host: config.host,
    port: config.port,
    username: config.username,
    auth: 'offline',
    version: config.version,
  })
  current = bot
  sendTickEndAfterMoves(bot)
  bot.loadPlugin(pathfinder)
  let spawnedAt: number | undefined

  bot.once('spawn', () => {
    spawnedAt = Date.now()
    bot.pathfinder.setMovements(new Movements(bot))
    bot.chat(`/login ${config.password}`)
    log('spawned and sent /login')
  })

  bot.on('messagestr', (message) => log('[server]', message))

  bot.on('chat', (username, message) => {
    if (username === bot.username) return
    const [command, ...args] = message.trim().split(/\s+/)
    if (command === '!come') void come(bot, username, args)
  })

  bot.on('kicked', (reason) => log('kicked:', typeof reason === 'string' ? reason : JSON.stringify(reason)))
  bot.on('error', (err) => log('error:', err.message))

  bot.once('end', (reason) => {
    current = undefined
    if (shuttingDown) return
    if (spawnedAt && Date.now() - spawnedAt > STABLE_MS) failures = 0
    const delay = Math.min(RECONNECT_BASE_MS * 2 ** failures, RECONNECT_MAX_MS)
    failures++
    log(`disconnected (${reason}); reconnecting in ${delay / 1000}s`)
    setTimeout(connect, delay)
  })
}

/**
 * Walks to whoever said !come, or to the coordinates they gave: !come x y z,
 * or !come x z when the height is unknown. The bot only sees players within
 * its view distance, so coordinates are how a player further away calls it.
 * A newer !come takes over the walk from an older one.
 */
async function come(bot: Bot, username: string, args: string[]): Promise<void> {
  const goal = args.length > 0 ? goalAt(args) : goalAtPlayer(bot, username)
  if (!goal) {
    bot.chat(args.length > 0
      ? 'Coordinates go like !come <x> <y> <z>, or !come <x> <z>.'
      : `I can't see you, ${username}. Tell me where you are: !come <x> <y> <z>.`)
    return
  }
  bot.chat('On my way.')
  try {
    await bot.pathfinder.goto(goal)
    bot.chat('Here.')
  } catch (err) {
    if ((err as Error).name === 'GoalChanged') return
    bot.chat(`I couldn't get there: ${(err as Error).message}`)
  }
}

function goalAtPlayer(bot: Bot, username: string) {
  const target = bot.players[username]?.entity
  if (!target) return undefined
  const { x, y, z } = target.position
  return new goals.GoalNear(x, y, z, ARRIVED)
}

function goalAt(args: string[]) {
  const coords = args.map(Number)
  if (!coords.every(Number.isFinite)) return undefined
  const [a, b, c] = coords
  if (coords.length === 3) return new goals.GoalNear(a, b, c, ARRIVED)
  if (coords.length === 2) return new goals.GoalNearXZ(a, b, ARRIVED)
  return undefined
}

function shutdown(): void {
  shuttingDown = true
  log('shutting down')
  current?.quit()
  setTimeout(() => process.exit(0), 1_000).unref()
}

process.on('SIGTERM', shutdown)
process.on('SIGINT', shutdown)

connect()
