local stock = tonumber(redis.call('get', KEYS[1]))
if not stock then
  return -1
end
local cnt = tonumber(ARGV[1])
if stock < cnt then
  return 0
end
redis.call('decrby', KEYS[1], cnt)
return 1
