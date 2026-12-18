-- KEYS
local idxKey   = KEYS[1]

-- ARGV: 1: prefix, 2: id, 3: indexName, 4: indexValue
local prefix   = ARGV[1]
local id       = ARGV[2]
local idxName  = ARGV[3]
local idxValue = ARGV[4]

local valKey   = prefix .. ":__val__:" .. id
local metaKey  = prefix .. ":__meta__:" .. id .. ":" .. idxName

if redis.call('EXISTS', valKey) == 1 and redis.call('SISMEMBER', metaKey, idxValue) == 1 then
  return 0
end

redis.call('SREM', idxKey, id)
if redis.call('SCARD', idxKey) == 0 then
  redis.call('DEL', idxKey)
end

return 1
